package dev.intuitile.launcher;

import java.util.ArrayList;
import java.util.List;

/**
 * The user's saved connections: a name and the command that opens it, such as
 * "ssh user@host -p 22". Kept on the phone only, never exported. Free of Android classes.
 */
final class Hosts {
    static final class Host {
        final String name, command;
        Host(String name, String command) {
            this.name = name;
            this.command = command;
        }
    }

    private Hosts() {}

    /** One "name TAB command" per line; anything else is skipped. */
    static List<Host> parse(String saved) {
        List<Host> all = new ArrayList<>();
        for (String line : saved.split("\n")) {
            String[] part = line.split("\t", 2);
            if (part.length == 2 && valid(part[0], part[1])) all.add(new Host(part[0], part[1]));
        }
        return all;
    }

    static String save(List<Host> all) {
        StringBuilder out = new StringBuilder();
        for (Host h : all) out.append(h.name).append('\t').append(h.command).append('\n');
        return out.toString();
    }

    /** Single lines, not empty, and of a sane length. */
    static boolean valid(String name, String command) {
        return !name.trim().isEmpty() && !command.trim().isEmpty() && name.length() <= 40
                && command.length() <= 300 && !(name + command).matches("(?s).*[\t\n\r].*");
    }
}
