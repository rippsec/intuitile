package dev.intuitile.launcher;

import java.util.List;

public class HostsTest {
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    public static void main(String[] args) {
        List<Hosts.Host> h = Hosts.parse("box\tssh me@box -p 2222\nbroken\n\tno name\nlab\tmosh lab\n");
        check(h.size() == 2, "two valid lines");
        check(h.get(0).name.equals("box") && h.get(0).command.equals("ssh me@box -p 2222"), "fields");
        check(Hosts.parse(Hosts.save(h)).size() == 2, "round trip");
        check(Hosts.save(Hosts.parse(Hosts.save(h))).equals(Hosts.save(h)), "stable");
        check(!Hosts.valid("a", "ssh x\nrm"), "no second line");
        check(!Hosts.valid(" ", "ssh x"), "needs a name");
        check(Hosts.parse("").isEmpty(), "empty");
        Hosts.Target t = Hosts.ssh("ssh me@box -p 2222");
        check(t != null && t.user.equals("me") && t.host.equals("box") && t.port == 2222, "ssh with port");
        t = Hosts.ssh("ssh -p2200 -i key -A me@192.0.2.10");
        check(t != null && t.port == 2200 && t.host.equals("192.0.2.10"), "options before");
        t = Hosts.ssh("ssh -l root lab");
        check(t != null && t.user.equals("root") && t.port == 22, "-l user");
        t = Hosts.ssh("ssh ssh://me@[2001:db8::1]:2022");
        check(t != null && t.host.equals("2001:db8::1") && t.port == 2022, "uri with v6");
        check(Hosts.ssh("mosh me@box") == null, "not ssh");
        check(Hosts.ssh("ssh box") == null, "no user");
        check(Hosts.ssh("ssh me@box uptime") == null, "remote command");
        check(Hosts.ssh("ssh me@box -p") == null, "missing value");
        check(Hosts.ssh("ssh me@box;rm") == null, "odd host");
        System.out.println("HostsTest ok");
    }
}
