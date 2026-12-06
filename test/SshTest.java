package dev.intuitile.launcher;

import java.math.BigInteger;

public class SshTest {
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    public static void main(String[] args) throws Exception {
        check(Ssh.base64("".getBytes()).equals(""), "empty");
        check(Ssh.base64("f".getBytes()).equals("Zg=="), "one");
        check(Ssh.base64("fo".getBytes()).equals("Zm8="), "two");
        check(Ssh.base64("foobar".getBytes()).equals("Zm9vYmFy"), "six");
        BigInteger r = new BigInteger("80" + "11".repeat(31), 16), s = BigInteger.valueOf(5);
        byte[] ssh = Ssh.derToSsh(Ssh.der(r, s));
        Ssh.In in = new Ssh.In(ssh);
        check(in.mpint().equals(r) && in.mpint().equals(s) && in.left() == 0, "signature round trip");
        check(Ssh.fingerprint(new byte[] {1}).startsWith("SHA256:") && !Ssh.fingerprint(new byte[] {1}).endsWith("="),
                "fingerprint form");
        try {
            Ssh.derToSsh(new byte[] {0x30, 2, 2});
            check(false, "short signature refused");
        } catch (Ssh.SshException expected) {
            // refused
        }
        System.out.println("SshTest ok");
    }
}
