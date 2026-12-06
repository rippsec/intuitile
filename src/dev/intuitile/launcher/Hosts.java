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

    /** Where an ssh command goes, for the built in terminal. */
    static final class Target {
        final String user, host;
        final int port;
        Target(String user, String host, int port) {
            this.user = user;
            this.host = host;
            this.port = port;
        }
    }

    /** ssh's options that take a value, which must be skipped with it. */
    private static final String WITH_VALUE = "BbcDEeFIiJLlmOoPpQRSWw";

    private Hosts() {}

    /**
     * The user, host and port of "ssh [options] [user@]host [-p port]" or
     * "ssh ssh://user@host:port"; null for anything else, such as mosh. The user is
     * needed: there is no local account name to fall back on.
     */
    static Target ssh(String command) {
        String[] word = command.trim().split("\\s+");
        if (word.length < 2 || !word[0].equals("ssh")) return null;
        String user = null, dest = null;
        int port = 22;
        for (int i = 1; i < word.length; i++) {
            String w = word[i];
            if (w.startsWith("-") && w.length() >= 2) {
                char flag = w.charAt(1);
                if (WITH_VALUE.indexOf(flag) < 0) continue;
                String value = w.length() > 2 ? w.substring(2) : i + 1 < word.length ? word[++i] : null;
                if (value == null) return null;
                if (flag == 'p') port = number(value);
                if (flag == 'l') user = value;
            } else if (dest == null) {
                dest = w;
            } else {
                return null; // a remote command: not for an interactive terminal
            }
        }
        if (dest == null) return null;
        if (dest.startsWith("ssh://")) {
            dest = dest.substring(6);
            int colon = dest.lastIndexOf(':');
            if (colon > dest.indexOf('@') && colon > 0 && dest.indexOf(']') < colon) {
                port = number(dest.substring(colon + 1));
                dest = dest.substring(0, colon);
            }
        }
        int at = dest.lastIndexOf('@');
        if (at >= 0) {
            user = dest.substring(0, at);
            dest = dest.substring(at + 1);
        }
        if (dest.startsWith("[") && dest.endsWith("]")) dest = dest.substring(1, dest.length() - 1);
        if (user == null || user.isEmpty() || dest.isEmpty() || port <= 0 || port > 65535
                || !dest.matches("[A-Za-z0-9._:%-]+")) {
            return null;
        }
        return new Target(user, dest, port);
    }

    private static int number(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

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
