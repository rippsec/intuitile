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
        System.out.println("HostsTest ok");
    }
}
