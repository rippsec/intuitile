package dev.intuitile.launcher;

import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * One terminal session in a tile: an SSH connection and the screen it draws on. Sessions
 * outlive the screen being rebuilt; they end when the shell does, or when closed. Questions
 * (the server's key, passwords) are asked inside the terminal, as ssh asks them.
 */
final class Terminal implements Ssh.Ui {
    /** Open sessions by widget name ("terminal:1"). */
    static final Map<String, Terminal> OPEN = new HashMap<>();
    static final String KEY = "intuitile-ssh";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    final String widget, name;
    final Hosts.Target target;
    final Screen screen;
    private final SharedPreferences prefs;
    private final Ssh ssh;
    /** Redraws whatever shows this session; set by the view. */
    Runnable changed;
    /** Called once the session is over and its last words were seen. */
    Runnable finished;
    volatile boolean ended;

    // a question being answered: the line typed so far, or null
    private final Object asking = new Object();
    private StringBuilder typing;
    private boolean echo, answered;
    private String answer;

    private Terminal(SharedPreferences prefs, String widget, Hosts.Host host, Hosts.Target target, int cols, int rows) {
        this.prefs = prefs;
        this.widget = widget;
        this.name = host.name;
        this.target = target;
        screen = new Screen(cols, rows, 3000, this::send);
        ssh = new Ssh(target.host, target.port, target.user, key(), this);
        ssh.size(cols, rows);
    }

    static Terminal start(SharedPreferences prefs, String widget, Hosts.Host host, Hosts.Target target,
                          int cols, int rows) {
        Terminal t = new Terminal(prefs, widget, host, target, cols, rows);
        OPEN.put(widget, t);
        t.show("connecting to " + target.user + "@" + target.host + " port " + target.port + " ...\r\n");
        new Thread(() -> {
            String why;
            try {
                t.ssh.run();
                why = "connection closed";
            } catch (IOException e) {
                why = e.getMessage() == null ? e.toString() : e.getMessage();
            } catch (RuntimeException e) {
                why = "failed: " + e;
            }
            t.end(why);
        }, "ssh-" + widget).start();
        return t;
    }

    private void end(String why) {
        ended = true;
        synchronized (asking) {
            asking.notifyAll();
        }
        show("\r\n\033[0m[" + why + ": tap or press enter to close]\r\n");
    }

    /** Ends the session now and forgets it. */
    void close() {
        ended = true;
        ssh.close();
        synchronized (asking) {
            asking.notifyAll();
        }
        OPEN.remove(widget);
    }

    void resize(int cols, int rows) {
        screen.resize(cols, rows);
        ssh.resize(cols, rows);
    }

    /** Bytes the program should get: answers from the screen. */
    private void send(byte[] data) {
        if (!ended) ssh.send(data);
    }

    /** What the user typed. On the main thread. */
    void type(byte[] data) {
        synchronized (asking) {
            if (typing != null && !answered) {
                answerWith(new String(data, StandardCharsets.UTF_8));
                return;
            }
        }
        if (ended) {
            for (byte b : data) {
                if (b == '\r' || b == '\n') {
                    done();
                    return;
                }
            }
            return;
        }
        ssh.send(data);
    }

    /** Leaves an ended session for the list of connections. */
    void done() {
        close();
        if (finished != null) finished.run();
    }

    // must hold asking
    private void answerWith(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\r' || c == '\n') {
                answer = typing.toString();
                answered = true;
                asking.notifyAll();
                show("\r\n");
                return;
            } else if (c == 3) { // ctrl-c
                answer = null;
                answered = true;
                asking.notifyAll();
                show("^C\r\n");
                return;
            } else if (c == 0x7f || c == '\b') {
                if (typing.length() > 0) {
                    typing.setLength(typing.length() - 1);
                    if (echo) show("\b \b");
                }
            } else if (c >= 0x20 && typing.length() < 1000) {
                typing.append(c);
                if (echo) show(String.valueOf(c));
            }
        }
    }

    private void show(String text) {
        byte[] b = text.getBytes(StandardCharsets.UTF_8);
        output(b, b.length);
    }

    // ---- Ssh.Ui, on the connection's thread ----

    @Override public void output(byte[] data, int length) {
        byte[] copy = Arrays.copyOf(data, length);
        MAIN.post(() -> {
            screen.write(copy, copy.length);
            if (changed != null) changed.run();
        });
    }

    @Override public String ask(String prompt, boolean shown) {
        synchronized (asking) {
            typing = new StringBuilder();
            echo = shown;
            answered = false;
            answer = null;
        }
        show(prompt);
        synchronized (asking) {
            try {
                while (!answered && !ended) asking.wait();
            } catch (InterruptedException e) {
                return null;
            }
            typing = null;
            return ended ? null : answer;
        }
    }

    /** Known keys, one "host:port TAB type TAB key" per line, kept on this phone only. */
    @Override public boolean trust(String type, String fingerprint, byte[] key) {
        String where = target.host + ":" + target.port, mine = Ssh.base64(key);
        boolean otherType = false;
        for (String line : prefs.getString("knownHosts", "").split("\n")) {
            String[] part = line.split("\t");
            if (part.length != 3 || !part[0].equals(where)) continue;
            if (part[1].equals(type) && part[2].equals(mine)) return true;
            if (part[1].equals(type)) {
                show("\r\n\033[1;31m@@@ WARNING: THE KEY OF " + where + " HAS CHANGED @@@\033[0m\r\n"
                        + "Someone could be listening in, or the computer was reinstalled.\r\n"
                        + type + " key fingerprint is " + fingerprint + ".\r\n"
                        + "If the change is expected, forget the old key in the terminal's settings.\r\n");
                return false;
            }
            otherType = true;
        }
        show("The authenticity of host '" + where + "' can't be established.\r\n"
                + (otherType ? "It was known by a key of another kind.\r\n" : "")
                + type + " key fingerprint is " + fingerprint + ".\r\n");
        String reply = ask("Are you sure you want to continue connecting (yes/no)? ", true);
        while (reply != null && !reply.equalsIgnoreCase("yes") && !reply.equalsIgnoreCase("no")) {
            reply = ask("Please type 'yes' or 'no': ", true);
        }
        if (reply == null || !reply.equalsIgnoreCase("yes")) return false;
        synchronized (Terminal.class) {
            String all = prefs.getString("knownHosts", "");
            prefs.edit().putString("knownHosts", all + where + "\t" + type + "\t" + mine + "\n").apply();
        }
        show("Permanently added '" + where + "' to the known hosts.\r\n");
        return true;
    }

    static int known(SharedPreferences prefs) {
        String all = prefs.getString("knownHosts", "").trim();
        return all.isEmpty() ? 0 : all.split("\n").length;
    }

    // ---- this phone's key ----

    /** The key kept in Android's keystore, which never leaves it; null if not made yet. */
    static Ssh.Signer key() {
        if (Build.VERSION.SDK_INT < 23) return null;
        try {
            KeyStore store = KeyStore.getInstance("AndroidKeyStore");
            store.load(null);
            if (!store.containsAlias(KEY)) return null;
            PrivateKey secret = (PrivateKey) store.getKey(KEY, null);
            ECPublicKey open = (ECPublicKey) store.getCertificate(KEY).getPublicKey();
            return new Ssh.Signer() {
                @Override public ECPublicKey publicKey() { return open; }
                @Override public byte[] sign(byte[] data) throws GeneralSecurityException {
                    Signature s = Signature.getInstance("SHA256withECDSA");
                    s.initSign(secret);
                    s.update(data);
                    return s.sign();
                }
            };
        } catch (GeneralSecurityException | IOException e) {
            return null;
        }
    }

    /** Makes the key; it needs Android 6. */
    static void makeKey() throws GeneralSecurityException {
        if (Build.VERSION.SDK_INT < 23) throw new GeneralSecurityException("keys need Android 6 or newer");
        KeyPairGenerator g = KeyPairGenerator.getInstance(android.security.keystore.KeyProperties.KEY_ALGORITHM_EC,
                "AndroidKeyStore");
        g.initialize(new android.security.keystore.KeyGenParameterSpec.Builder(KEY,
                android.security.keystore.KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                .setDigests(android.security.keystore.KeyProperties.DIGEST_SHA256)
                .build());
        g.generateKeyPair();
    }

    static void forgetKey() throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        store.deleteEntry(KEY);
    }
}
