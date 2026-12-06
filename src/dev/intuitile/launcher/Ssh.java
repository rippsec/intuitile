package dev.intuitile.launcher;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * A small SSH client for one interactive shell: ECDH on P-256, AES-CTR with HMAC-SHA2
 * (encrypt-then-MAC preferred), host keys checked by the caller, and login by key,
 * keyboard-interactive or password. Strict key exchange (the Terrapin fix) is used
 * when the server offers it. Only the platform's own cryptography is used, so it runs
 * on Android and on a desktop JDK alike. Free of Android classes.
 */
final class Ssh {
    /** What the connection needs from whoever shows it. Called on the connection's thread. */
    interface Ui {
        /** Bytes from the shell, and the server's banner. */
        void output(byte[] data, int length);
        /** Whether to go on with this server key: "type", its SHA256 fingerprint and the key itself. */
        boolean trust(String type, String fingerprint, byte[] key);
        /** A line typed by the user, or null if cancelled. */
        String ask(String prompt, boolean echo);
    }

    /** The user's key: an ECDSA P-256 key that signs and returns DER, as Java does. */
    interface Signer {
        ECPublicKey publicKey();
        byte[] sign(byte[] data) throws GeneralSecurityException;
    }

    static final class SshException extends IOException {
        SshException(String why) { super(why); }
    }

    private static final int DISCONNECT = 1, IGNORE = 2, UNIMPLEMENTED = 3, DEBUG = 4,
            SERVICE_REQUEST = 5, SERVICE_ACCEPT = 6, EXT_INFO = 7, KEXINIT = 20, NEWKEYS = 21,
            ECDH_INIT = 30, ECDH_REPLY = 31, AUTH_REQUEST = 50, AUTH_FAILURE = 51, AUTH_SUCCESS = 52,
            AUTH_BANNER = 53, AUTH_60 = 60, AUTH_INFO_RESPONSE = 61, GLOBAL_REQUEST = 80,
            REQUEST_FAILURE = 82, CHANNEL_OPEN = 90, OPEN_CONFIRMATION = 91, OPEN_FAILURE = 92,
            WINDOW_ADJUST = 93, CHANNEL_DATA = 94, EXTENDED_DATA = 95, CHANNEL_EOF = 96,
            CHANNEL_CLOSE = 97, CHANNEL_REQUEST = 98, CHANNEL_SUCCESS = 99, CHANNEL_FAILURE = 100;

    static final String ECDSA = "ecdsa-sha2-nistp256";
    private static final String VERSION = "SSH-2.0-intuitile";
    /** The suffix of OpenSSH's own algorithm names, such as the encrypt-then-MAC ones. */
    private static final String OPENSSH = "@openssh.com";
    private static final String ETM = "-etm" + OPENSSH;
    private static final int WINDOW = 1 << 21, MAX_PACKET = 32768, LONGEST = 256 * 1024;
    /** The DER header of an Ed25519 public key, before its 32 bytes. */
    private static final byte[] ED25519_HEADER = {0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00};

    private final String host, user;
    private final int port;
    private final Signer key;
    private final Ui ui;
    private final SecureRandom random = new SecureRandom();

    private Socket socket;
    private InputStream in;
    private OutputStream out;
    private byte[] serverVersion, sessionId, hostKey;
    private boolean strict;
    private ECParameterSpec curve;

    // both directions' packet state; "out" only under lock
    private Cipher encOut, encIn;
    private Mac macOut, macIn;
    private boolean etmOut, etmIn;
    private int seqOut, seqIn, blockOut = 8, blockIn = 8;

    private final Object lock = new Object();
    private boolean kexing, closed;
    private long remoteWindow;
    private int remoteChannel = -1, remoteMax = MAX_PACKET;
    private long localWindow = WINDOW;
    private final ArrayDeque<byte[]> pending = new ArrayDeque<>();
    private int cols = 80, rows = 24;
    private boolean resized;

    Ssh(String host, int port, String user, Signer key, Ui ui) {
        this.host = host;
        this.port = port;
        this.user = user;
        this.key = key;
        this.ui = ui;
    }

    /** Sets the first size; later changes go through resize. */
    void size(int cols, int rows) {
        this.cols = cols;
        this.rows = rows;
    }

    /**
     * Connects, logs in and runs the shell until it ends: call it on its own thread.
     * Returns normally when the shell exits; throws with a readable reason otherwise.
     */
    void run() throws IOException {
        try {
            socket = new Socket();
            socket.connect(new InetSocketAddress(host, port), 15000);
            socket.setTcpNoDelay(true);
            socket.setKeepAlive(true);
            in = new java.io.BufferedInputStream(socket.getInputStream(), 65536);
            out = new java.io.BufferedOutputStream(socket.getOutputStream(), 65536);
            versions();
            kex(null);
            login();
            shell();
            Thread writer = new Thread(this::writeLoop, "ssh-writer");
            writer.start();
            readLoop();
        } catch (GeneralSecurityException e) {
            throw new SshException("cryptography failed: " + e.getMessage());
        } finally {
            close();
        }
    }

    /** Typed bytes, sent in order; ignored once closed. */
    void send(byte[] data) {
        synchronized (lock) {
            if (closed) return;
            pending.add(data);
            lock.notifyAll();
        }
    }

    void resize(int cols, int rows) {
        synchronized (lock) {
            if (cols == this.cols && rows == this.rows) return;
            this.cols = cols;
            this.rows = rows;
            resized = true;
            lock.notifyAll();
        }
    }

    void close() {
        synchronized (lock) {
            closed = true;
            lock.notifyAll();
        }
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {
            // closing anyway
        }
    }

    // ---- version and key exchange ----

    private void versions() throws IOException {
        out.write((VERSION + "\r\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();
        // servers may say something before their version line
        for (int lines = 0; lines < 50; lines++) {
            String line = readLine();
            if (line.startsWith("SSH-")) {
                if (!line.startsWith("SSH-2.0-") && !line.startsWith("SSH-1.99-")) {
                    throw new SshException("the server speaks an old SSH: " + line);
                }
                serverVersion = line.getBytes(StandardCharsets.UTF_8);
                return;
            }
        }
        throw new SshException("no SSH server answered");
    }

    private String readLine() throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        while (true) {
            int b = in.read();
            if (b < 0) throw new SshException("the server closed the connection");
            if (b == '\n') break;
            if (line.size() > 255) throw new SshException("no SSH server answered");
            line.write(b);
        }
        String s = new String(line.toByteArray(), StandardCharsets.UTF_8);
        return s.endsWith("\r") ? s.substring(0, s.length() - 1) : s;
    }

    private static boolean ed25519() {
        try {
            KeyFactory.getInstance("Ed25519");
            Signature.getInstance("Ed25519");
            return true;
        } catch (GeneralSecurityException e) {
            return false;
        }
    }

    private byte[] kexInit() {
        byte[] cookie = new byte[16];
        random.nextBytes(cookie);
        String hostKeys = (ed25519() ? "ssh-ed25519," : "") + ECDSA + ",rsa-sha2-512,rsa-sha2-256";
        String ciphers = "aes128-ctr,aes256-ctr";
        String macs = "hmac-sha2-256" + ETM + ",hmac-sha2-512" + ETM + ",hmac-sha2-256,hmac-sha2-512";
        return new Out(KEXINIT).raw(cookie)
                .str("ecdh-sha2-nistp256" + (sessionId == null ? ",kex-strict-c-v00" + OPENSSH : ""))
                .str(hostKeys).str(ciphers).str(ciphers).str(macs).str(macs).str("none").str("none")
                .str("").str("").bool(false).u32(0).bytes();
    }

    private static String choose(String ours, String theirs, String what) throws SshException {
        List<String> offered = Arrays.asList(theirs.split(","));
        for (String name : ours.split(",")) if (offered.contains(name)) return name;
        throw new SshException("no " + what + " in common with the server (it offers " + theirs + ")");
    }

    /** A key exchange: the first, or a later one the server started with its KEXINIT. */
    private void kex(byte[] theirs) throws IOException, GeneralSecurityException {
        synchronized (lock) {
            kexing = true;
        }
        byte[] ours = kexInit();
        writeKex(ours);
        if (theirs == null) theirs = expect(KEXINIT);
        In t = new In(theirs);
        t.b();
        t.raw(16);
        String kexAlgs = t.text(), hostAlgs = t.text(), encCs = t.text(), encSc = t.text(),
                macCs = t.text(), macSc = t.text(), compCs = t.text(), compSc = t.text();
        t.text();
        t.text();
        boolean guessFollows = t.bool();
        In o = new In(ours);
        o.b();
        o.raw(16);
        String kexAlg = choose(o.text(), kexAlgs, "key exchange");
        String hostAlg = choose(o.text(), hostAlgs, "host key type");
        String cipherOut = choose(o.text(), encCs, "cipher"), cipherIn = choose(o.text(), encSc, "cipher");
        String macNameOut = choose(o.text(), macCs, "MAC"), macNameIn = choose(o.text(), macSc, "MAC");
        choose("none", compCs, "compression");
        choose("none", compSc, "compression");
        if (sessionId == null) strict = Arrays.asList(kexAlgs.split(",")).contains("kex-strict-s-v00" + OPENSSH);
        if (guessFollows && !kexAlgs.split(",")[0].equals(kexAlg)) readPacket(); // a wrong guess is dropped

        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair mine = g.generateKeyPair();
        curve = ((ECPublicKey) mine.getPublic()).getParams();
        byte[] qc = point(((ECPublicKey) mine.getPublic()).getW());
        writeKex(new Out(ECDH_INIT).str(qc).bytes());
        In reply = new In(expect(ECDH_REPLY));
        reply.b();
        byte[] ks = reply.str(), qs = reply.str(), signature = reply.str();
        PublicKey theirsKey = KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(unpoint(qs), curve));
        KeyAgreement agree = KeyAgreement.getInstance("ECDH");
        agree.init(mine.getPrivate());
        agree.doPhase(theirsKey, true);
        BigInteger k = new BigInteger(1, agree.generateSecret());
        byte[] h = sha256(new Out().str(VERSION.getBytes(StandardCharsets.US_ASCII)).str(serverVersion)
                .str(ours).str(theirs).str(ks).str(qc).str(qs).mpint(k).bytes());
        verify(hostAlg, ks, signature, h);
        if (hostKey == null) {
            String type = new In(ks).text();
            if (!ui.trust(type, fingerprint(ks), ks)) throw new SshException("the server's key was not accepted");
            hostKey = ks;
            sessionId = h;
        } else if (!Arrays.equals(hostKey, ks)) {
            throw new SshException("the server's key changed during the session");
        }
        writeKex(new Out(NEWKEYS).bytes());
        synchronized (lock) {
            encOut = cipher(cipherOut, Cipher.ENCRYPT_MODE, derive(k, h, 'C', keyLength(cipherOut)), derive(k, h, 'A', 16));
            macOut = mac(macNameOut, derive(k, h, 'E', macLength(macNameOut)));
            etmOut = macNameOut.endsWith(ETM);
            blockOut = 16;
            if (strict) seqOut = 0;
        }
        expect(NEWKEYS);
        encIn = cipher(cipherIn, Cipher.DECRYPT_MODE, derive(k, h, 'D', keyLength(cipherIn)), derive(k, h, 'B', 16));
        macIn = mac(macNameIn, derive(k, h, 'F', macLength(macNameIn)));
        etmIn = macNameIn.endsWith(ETM);
        blockIn = 16;
        if (strict) seqIn = 0;
        synchronized (lock) {
            kexing = false;
            lock.notifyAll();
        }
    }

    private static int keyLength(String cipher) {
        return cipher.startsWith("aes256") ? 32 : 16;
    }

    private static int macLength(String mac) {
        return mac.startsWith("hmac-sha2-512") ? 64 : 32;
    }

    private static Cipher cipher(String name, int mode, byte[] key, byte[] iv) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/CTR/NoPadding");
        c.init(mode, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
        return c;
    }

    private static Mac mac(String name, byte[] key) throws GeneralSecurityException {
        String java = name.startsWith("hmac-sha2-512") ? "HmacSHA512" : "HmacSHA256";
        Mac m = Mac.getInstance(java);
        m.init(new SecretKeySpec(key, java));
        return m;
    }

    private byte[] derive(BigInteger k, byte[] h, char letter, int length) throws GeneralSecurityException {
        byte[] kk = new Out().mpint(k).bytes();
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        d.update(kk);
        d.update(h);
        d.update((byte) letter);
        d.update(sessionId == null ? h : sessionId);
        byte[] got = d.digest();
        while (got.length < length) {
            d.update(kk);
            d.update(h);
            d.update(got);
            byte[] more = d.digest();
            byte[] both = Arrays.copyOf(got, got.length + more.length);
            System.arraycopy(more, 0, both, got.length, more.length);
            got = both;
        }
        return Arrays.copyOf(got, length);
    }

    /** Checks the server's signature of the exchange hash with the key it sent. */
    private void verify(String alg, byte[] ks, byte[] sigBlob, byte[] h) throws IOException, GeneralSecurityException {
        In k = new In(ks);
        String type = k.text();
        In s = new In(sigBlob);
        String sigType = s.text();
        byte[] sig = s.str();
        if (!sigType.equals(alg)) throw new SshException("the server signed with " + sigType + ", not " + alg);
        Signature check;
        PublicKey pk;
        switch (alg) {
            case ECDSA:
                if (!type.equals(ECDSA) || !k.text().equals("nistp256")) throw new SshException("bad server key");
                pk = KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(unpoint(k.str()), curve));
                check = Signature.getInstance("SHA256withECDSA");
                In rs = new In(sig);
                sig = der(rs.mpint(), rs.mpint());
                break;
            case "rsa-sha2-256":
            case "rsa-sha2-512":
                if (!type.equals("ssh-rsa")) throw new SshException("bad server key");
                BigInteger e = k.mpint(), n = k.mpint();
                pk = KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(n, e));
                check = Signature.getInstance(alg.endsWith("512") ? "SHA512withRSA" : "SHA256withRSA");
                break;
            case "ssh-ed25519":
                if (!type.equals(alg)) throw new SshException("bad server key");
                byte[] raw = k.str();
                byte[] encoded = Arrays.copyOf(ED25519_HEADER, ED25519_HEADER.length + raw.length);
                System.arraycopy(raw, 0, encoded, ED25519_HEADER.length, raw.length);
                pk = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(encoded));
                check = Signature.getInstance("Ed25519");
                break;
            default:
                throw new SshException("unsupported host key " + alg);
        }
        check.initVerify(pk);
        check.update(h);
        if (!check.verify(sig)) throw new SshException("the server's signature does not match its key");
    }

    // ---- login ----

    private void login() throws IOException, GeneralSecurityException {
        write(new Out(SERVICE_REQUEST).str("ssh-userauth").bytes());
        while (true) {
            byte[] p = readPacket();
            if (p[0] == SERVICE_ACCEPT) break;
            if (p[0] != EXT_INFO) throw unexpected(p[0]);
        }
        write(request("none").bytes());
        String last = "none";
        boolean triedKey = false;
        int passwords = 0, prompts = 0;
        while (true) {
            byte[] p = readPacket();
            In r = new In(p);
            int type = r.b();
            if (type == AUTH_SUCCESS) return;
            if (type == AUTH_BANNER) {
                byte[] text = r.text().replace("\r\n", "\n").replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8);
                ui.output(text, text.length);
            } else if (type == AUTH_60 && last.equals("keyboard-interactive")) {
                r.text();
                String instruction = r.text();
                r.text();
                int count = r.i32();
                if (count > 20) throw new SshException("too many questions from the server");
                if (!instruction.isEmpty()) {
                    byte[] text = (instruction + "\r\n").getBytes(StandardCharsets.UTF_8);
                    ui.output(text, text.length);
                }
                Out answer = new Out(AUTH_INFO_RESPONSE).u32(count);
                for (int i = 0; i < count; i++) {
                    String prompt = r.text();
                    boolean echo = r.bool();
                    String typed = ui.ask(prompt, echo);
                    if (typed == null) throw new SshException("cancelled");
                    answer.str(typed);
                }
                write(answer.bytes());
            } else if (type == AUTH_60) {
                throw new SshException(last.equals("password")
                        ? "the server wants a new password: change it once with another client"
                        : "the server refused this phone's key");
            } else if (type == AUTH_FAILURE) {
                List<String> ways = Arrays.asList(r.text().split(","));
                if (key != null && !triedKey && ways.contains("publickey")) {
                    triedKey = true;
                    last = "publickey";
                    byte[] blob = publicBlob(key.publicKey());
                    byte[] signed = new Out().str(sessionId).raw(request("publickey").bool(true).str(ECDSA)
                            .str(blob).bytes()).bytes();
                    byte[] sig = new Out().str(ECDSA).str(derToSsh(key.sign(signed))).bytes();
                    write(request("publickey").bool(true).str(ECDSA).str(blob).str(sig).bytes());
                } else if (ways.contains("keyboard-interactive") && prompts < 3) {
                    prompts++;
                    last = "keyboard-interactive";
                    write(request("keyboard-interactive").str("").str("").bytes());
                } else if (ways.contains("password") && passwords < 3) {
                    passwords++;
                    last = "password";
                    String typed = ui.ask(user + "@" + host + "'s password: ", false);
                    if (typed == null) throw new SshException("cancelled");
                    write(request("password").bool(false).str(typed).bytes());
                } else {
                    throw new SshException("could not log in (the server takes: " + String.join(", ", ways) + ")");
                }
            } else {
                throw unexpected(type);
            }
        }
    }

    private Out request(String method) {
        return new Out(AUTH_REQUEST).str(user).str("ssh-connection").str(method);
    }

    /** The public half of an ECDSA P-256 key as SSH writes it. */
    static byte[] publicBlob(ECPublicKey k) {
        return new Out().str(ECDSA).str("nistp256").str(point(k.getW())).bytes();
    }

    /** The line for authorized_keys. */
    static String authorizedKey(ECPublicKey k, String comment) {
        return ECDSA + " " + base64(publicBlob(k)) + " " + comment;
    }

    // ---- the shell ----

    private void shell() throws IOException {
        write(new Out(CHANNEL_OPEN).str("session").u32(0).u32(WINDOW).u32(MAX_PACKET).bytes());
        while (remoteChannel < 0) {
            byte[] p = readPacket();
            In r = new In(p);
            int type = r.b();
            if (type == OPEN_FAILURE) {
                r.u32();
                r.u32();
                throw new SshException("the server would not open a shell: " + r.text());
            }
            if (type == OPEN_CONFIRMATION) {
                r.u32();
                int channel = r.i32();
                synchronized (lock) {
                    remoteWindow = r.u32();
                    remoteMax = (int) Math.min(MAX_PACKET, r.u32());
                    remoteChannel = channel;
                }
            } else {
                other(p);
            }
        }
        int c, h;
        synchronized (lock) {
            c = cols;
            h = rows;
            resized = false;
        }
        // VERASE 127, so that backspace erases with every server's defaults
        byte[] modes = {3, 0, 0, 0, 127, 0};
        write(new Out(CHANNEL_REQUEST).u32(remoteChannel).str("pty-req").bool(true).str("xterm-256color")
                .u32(c).u32(h).u32(0).u32(0).str(modes).bytes());
        answer("a terminal");
        write(new Out(CHANNEL_REQUEST).u32(remoteChannel).str("shell").bool(true).bytes());
        answer("a shell");
    }

    private void answer(String what) throws IOException {
        while (true) {
            byte[] p = readPacket();
            if (p[0] == CHANNEL_SUCCESS) return;
            if (p[0] == CHANNEL_FAILURE) throw new SshException("the server refused " + what);
            other(p);
        }
    }

    private void readLoop() throws IOException {
        while (true) {
            byte[] p = readPacket();
            if (p[0] == CHANNEL_CLOSE) {
                write(new Out(CHANNEL_CLOSE).u32(remoteChannel).bytes());
                return;
            }
            other(p);
        }
    }

    /** Messages that may come at any time once logged in. */
    private void other(byte[] p) throws IOException {
        In r = new In(p);
        int type = r.b();
        switch (type) {
            case CHANNEL_DATA:
            case EXTENDED_DATA:
                r.u32();
                if (type == EXTENDED_DATA) r.u32();
                int n = r.i32();
                if (n < 0 || n > r.left()) throw new SshException("bad packet from the server");
                ui.output(Arrays.copyOfRange(p, r.p, r.p + n), n);
                localWindow -= n;
                if (localWindow < WINDOW / 2) {
                    write(new Out(WINDOW_ADJUST).u32(remoteChannel).u32(WINDOW - localWindow).bytes());
                    localWindow = WINDOW;
                }
                break;
            case WINDOW_ADJUST:
                r.u32();
                long more = r.u32();
                synchronized (lock) {
                    remoteWindow = Math.min(0xffffffffL, remoteWindow + more);
                    lock.notifyAll();
                }
                break;
            case CHANNEL_REQUEST:
                r.u32();
                r.text();
                if (r.bool()) write(new Out(CHANNEL_FAILURE).u32(remoteChannel).bytes());
                break;
            case GLOBAL_REQUEST:
                r.text();
                if (r.bool()) write(new Out(REQUEST_FAILURE).bytes());
                break;
            case KEXINIT:
                try {
                    kex(p);
                } catch (GeneralSecurityException e) {
                    throw new SshException("cryptography failed: " + e.getMessage());
                }
                break;
            case CHANNEL_EOF:
            case CHANNEL_SUCCESS:
            case CHANNEL_FAILURE:
            case EXT_INFO:
                break;
            default:
                write(new Out(UNIMPLEMENTED).u32(seqIn - 1).bytes());
        }
    }

    /** Sends typed bytes and size changes, within the server's window. */
    private void writeLoop() {
        try {
            while (true) {
                byte[] data;
                boolean size;
                int c, h;
                synchronized (lock) {
                    while (!closed && pending.isEmpty() && !resized) lock.wait();
                    if (closed) return;
                    size = resized;
                    resized = false;
                    c = cols;
                    h = rows;
                    data = pending.poll();
                }
                if (size) {
                    write(new Out(CHANNEL_REQUEST).u32(remoteChannel).str("window-change").bool(false)
                            .u32(c).u32(h).u32(0).u32(0).bytes());
                }
                int at = 0;
                while (data != null && at < data.length) {
                    int n;
                    synchronized (lock) {
                        while (!closed && remoteWindow <= 0) lock.wait();
                        if (closed) return;
                        n = (int) Math.min(Math.min(remoteMax, remoteWindow), data.length - at);
                        remoteWindow -= n;
                    }
                    write(new Out(CHANNEL_DATA).u32(remoteChannel).str(Arrays.copyOfRange(data, at, at + n)).bytes());
                    at += n;
                }
            }
        } catch (IOException | InterruptedException e) {
            close();
        }
    }

    // ---- packets ----

    private SshException unexpected(int type) {
        return new SshException("unexpected message " + type + " from the server");
    }

    private byte[] expect(int type) throws IOException {
        byte[] p = readPacket();
        if (p[0] != type) throw unexpected(p[0]);
        return p;
    }

    /** The next packet that means something; a disconnect becomes an exception. */
    private byte[] readPacket() throws IOException {
        while (true) {
            byte[] p = readRaw();
            if (p.length == 0) throw new SshException("empty packet from the server");
            int type = p[0] & 0xff;
            if (type == IGNORE || type == DEBUG || type == UNIMPLEMENTED) continue;
            if (type == DISCONNECT) {
                In r = new In(p);
                r.b();
                r.u32();
                throw new SshException("the server hung up: " + r.text());
            }
            return p;
        }
    }

    private byte[] readFully(int n) throws IOException {
        byte[] b = new byte[n];
        int at = 0;
        while (at < n) {
            int got = in.read(b, at, n - at);
            if (got < 0) throw new EOFException("the connection was closed");
            at += got;
        }
        return b;
    }

    private static int u32(byte[] b, int at) {
        return (b[at] & 0xff) << 24 | (b[at + 1] & 0xff) << 16 | (b[at + 2] & 0xff) << 8 | b[at + 3] & 0xff;
    }

    private static byte[] u32(int v) {
        return new byte[] {(byte) (v >>> 24), (byte) (v >>> 16), (byte) (v >>> 8), (byte) v};
    }

    private static byte[] crypt(Cipher c, byte[] data) throws SshException {
        try {
            byte[] result = new byte[data.length];
            if (c.update(data, 0, data.length, result, 0) != data.length) throw new SshException("cipher stalled");
            return result;
        } catch (GeneralSecurityException e) {
            throw new SshException("cipher failed: " + e.getMessage());
        }
    }

    private byte[] readRaw() throws IOException {
        byte[] packet;
        if (encIn == null) {
            int length = u32(readFully(4), 0);
            if (length < 5 || length > LONGEST) throw new SshException("bad packet length from the server");
            packet = readFully(length);
        } else if (etmIn) {
            byte[] head = readFully(4);
            int length = u32(head, 0);
            if (length < 16 || length > LONGEST || length % blockIn != 0) {
                throw new SshException("bad packet length from the server");
            }
            byte[] sealed = readFully(length);
            byte[] tag = readFully(macIn.getMacLength());
            macIn.update(u32(seqIn));
            macIn.update(head);
            macIn.update(sealed);
            if (!MessageDigest.isEqual(macIn.doFinal(), tag)) throw new SshException("corrupted packet (MAC)");
            packet = crypt(encIn, sealed);
        } else {
            byte[] first = crypt(encIn, readFully(blockIn));
            int length = u32(first, 0);
            if (length < 12 || length > LONGEST || (length + 4) % blockIn != 0) {
                throw new SshException("bad packet length from the server");
            }
            byte[] rest = crypt(encIn, readFully(length + 4 - blockIn));
            byte[] tag = readFully(macIn.getMacLength());
            macIn.update(u32(seqIn));
            macIn.update(first);
            macIn.update(rest);
            if (!MessageDigest.isEqual(macIn.doFinal(), tag)) throw new SshException("corrupted packet (MAC)");
            packet = new byte[length];
            System.arraycopy(first, 4, packet, 0, first.length - 4);
            System.arraycopy(rest, 0, packet, first.length - 4, rest.length);
        }
        seqIn++;
        int pad = packet[0] & 0xff;
        if (pad < 4 || pad > packet.length - 1) throw new SshException("bad padding from the server");
        return Arrays.copyOfRange(packet, 1, packet.length - pad);
    }

    /** Key exchange messages go out even while others wait for it to end. */
    private void writeKex(byte[] payload) throws IOException {
        synchronized (lock) {
            writeRaw(payload);
        }
    }

    private void write(byte[] payload) throws IOException {
        synchronized (lock) {
            while (kexing && !closed) {
                try {
                    lock.wait();
                } catch (InterruptedException e) {
                    throw new SshException("interrupted");
                }
            }
            if (closed) throw new SshException("closed");
            writeRaw(payload);
        }
    }

    /** Must hold lock. */
    private void writeRaw(byte[] payload) throws IOException {
        boolean etm = encOut != null && etmOut;
        int block = Math.max(8, blockOut);
        int counted = (etm ? 1 : 5) + payload.length;
        int pad = block - counted % block;
        if (pad < 4) pad += block;
        int length = 1 + payload.length + pad;
        byte[] packet = new byte[4 + length];
        System.arraycopy(u32(length), 0, packet, 0, 4);
        packet[4] = (byte) pad;
        System.arraycopy(payload, 0, packet, 5, payload.length);
        byte[] padding = new byte[pad];
        random.nextBytes(padding);
        System.arraycopy(padding, 0, packet, 5 + payload.length, pad);
        if (encOut == null) {
            out.write(packet);
        } else if (etm) {
            byte[] sealed = crypt(encOut, Arrays.copyOfRange(packet, 4, packet.length));
            System.arraycopy(sealed, 0, packet, 4, sealed.length);
            macOut.update(u32(seqOut));
            macOut.update(packet);
            out.write(packet);
            out.write(macOut.doFinal());
        } else {
            macOut.update(u32(seqOut));
            macOut.update(packet);
            byte[] tag = macOut.doFinal();
            out.write(crypt(encOut, packet));
            out.write(tag);
        }
        out.flush();
        seqOut++;
    }

    // ---- encodings ----

    static byte[] point(ECPoint w) {
        byte[] p = new byte[65];
        p[0] = 4;
        put32(w.getAffineX(), p, 1);
        put32(w.getAffineY(), p, 33);
        return p;
    }

    private static void put32(BigInteger v, byte[] to, int at) {
        byte[] b = v.toByteArray();
        int skip = Math.max(0, b.length - 32);
        System.arraycopy(b, skip, to, at + 32 - (b.length - skip), b.length - skip);
    }

    private static ECPoint unpoint(byte[] p) throws SshException {
        if (p.length != 65 || p[0] != 4) throw new SshException("bad curve point from the server");
        return new ECPoint(new BigInteger(1, Arrays.copyOfRange(p, 1, 33)), new BigInteger(1, Arrays.copyOfRange(p, 33, 65)));
    }

    /** r and s as an ASN.1 sequence, the form Java's ECDSA reads. */
    static byte[] der(BigInteger r, BigInteger s) {
        byte[] rb = r.toByteArray(), sb = s.toByteArray();
        ByteArrayOutputStream d = new ByteArrayOutputStream();
        d.write(0x30);
        d.write(4 + rb.length + sb.length);
        d.write(2);
        d.write(rb.length);
        d.write(rb, 0, rb.length);
        d.write(2);
        d.write(sb.length);
        d.write(sb, 0, sb.length);
        return d.toByteArray();
    }

    /** Java's DER signature as SSH's two mpints. */
    static byte[] derToSsh(byte[] der) throws SshException {
        try {
            int at = 2;
            if ((der[1] & 0x80) != 0) at += der[1] & 0x7f;
            if (der[0] != 0x30 || der[at] != 2) throw new SshException("bad signature");
            int rl = der[at + 1];
            BigInteger r = new BigInteger(Arrays.copyOfRange(der, at + 2, at + 2 + rl));
            at += 2 + rl;
            if (der[at] != 2) throw new SshException("bad signature");
            int sl = der[at + 1];
            BigInteger s = new BigInteger(Arrays.copyOfRange(der, at + 2, at + 2 + sl));
            return new Out().mpint(r).mpint(s).bytes();
        } catch (ArrayIndexOutOfBoundsException e) {
            throw new SshException("bad signature");
        }
    }

    static String fingerprint(byte[] key) {
        String b = base64(sha256(key));
        while (b.endsWith("=")) b = b.substring(0, b.length() - 1);
        return "SHA256:" + b;
    }

    static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static String base64(byte[] data) {
        String abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < data.length; i += 3) {
            int n = (data[i] & 0xff) << 16 | (i + 1 < data.length ? (data[i + 1] & 0xff) << 8 : 0)
                    | (i + 2 < data.length ? data[i + 2] & 0xff : 0);
            s.append(abc.charAt(n >> 18 & 63)).append(abc.charAt(n >> 12 & 63));
            s.append(i + 1 < data.length ? abc.charAt(n >> 6 & 63) : '=');
            s.append(i + 2 < data.length ? abc.charAt(n & 63) : '=');
        }
        return s.toString();
    }

    static final class Out {
        private final ByteArrayOutputStream b = new ByteArrayOutputStream();
        Out() {}
        Out(int type) { b.write(type); }
        Out bool(boolean v) { b.write(v ? 1 : 0); return this; }
        Out u32(long v) { return raw(Ssh.u32((int) v)); }
        Out raw(byte[] v) { b.write(v, 0, v.length); return this; }
        Out str(byte[] v) { return u32(v.length).raw(v); }
        Out str(String v) { return str(v.getBytes(StandardCharsets.UTF_8)); }
        Out mpint(BigInteger v) { return str(v.signum() == 0 ? new byte[0] : v.toByteArray()); }
        byte[] bytes() { return b.toByteArray(); }
    }

    static final class In {
        private final byte[] d;
        int p;
        In(byte[] d) { this.d = d; }
        int left() { return d.length - p; }
        int b() throws SshException {
            if (p >= d.length) throw new SshException("short packet from the server");
            return d[p++] & 0xff;
        }
        boolean bool() throws SshException { return b() != 0; }
        int i32() throws SshException {
            if (left() < 4) throw new SshException("short packet from the server");
            int v = Ssh.u32(d, p);
            p += 4;
            return v;
        }
        long u32() throws SshException { return i32() & 0xffffffffL; }
        byte[] raw(int n) throws SshException {
            if (n < 0 || n > left()) throw new SshException("short packet from the server");
            byte[] v = Arrays.copyOfRange(d, p, p + n);
            p += n;
            return v;
        }
        byte[] str() throws SshException { return raw(i32()); }
        String text() throws SshException { return new String(str(), StandardCharsets.UTF_8); }
        BigInteger mpint() throws SshException {
            byte[] v = str();
            return v.length == 0 ? BigInteger.ZERO : new BigInteger(v);
        }
    }
}
