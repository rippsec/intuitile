package dev.intuitile.launcher;

import java.util.ArrayList;
import java.util.List;

/** The user's own themes, as text: one "name<TAB>color color ..." per line. */
final class Saved {
    private final List<String> names = new ArrayList<>();
    private final List<int[]> colours = new ArrayList<>();

    Saved(String text) {
        for (String line : text.split("\n")) {
            String[] part = line.split("\t");
            if (part.length != 2) continue;
            String[] hex = part[1].split(" ");
            int[] values = new int[Palette.ROLES.length];
            boolean good = hex.length == values.length;
            for (int i = 0; good && i < values.length; i++) {
                Integer c = Palette.parse(hex[i]);
                good = c != null;
                if (good) values[i] = c;
            }
            if (good) put(part[0], values);
        }
    }

    List<String> names() {
        return names;
    }

    /** A copy of the named theme's colours: a saved one, else a built in one. */
    int[] colours(String name) {
        int at = names.indexOf(name);
        return at >= 0 ? colours.get(at).clone() : Palette.preset(name);
    }

    /** Why a theme cannot be saved under this name, or null if it can. */
    String refusal(String name) {
        if (name.isEmpty()) return "Give the theme a name";
        if (name.contains("\t") || name.contains("\n")) return "Names are a single line";
        for (String built : Palette.NAMES) {
            if (built.equalsIgnoreCase(name)) return "That is a built-in theme: pick another name";
        }
        for (String own : names) {
            if (own.equalsIgnoreCase(name)) return "You already have a theme called " + own;
        }
        return null;
    }

    /** The first free custom_theme_N. */
    String nextName() {
        int n = 1;
        while (names.contains("custom_theme_" + n)) n++;
        return "custom_theme_" + n;
    }

    void put(String name, int[] values) {
        names.add(name);
        colours.add(values.clone());
    }

    void remove(String name) {
        int at = names.indexOf(name);
        if (at < 0) return;
        names.remove(at);
        colours.remove(at);
    }

    String text() {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < names.size(); i++) {
            out.append(names.get(i)).append('\t');
            for (int r = 0; r < colours.get(i).length; r++) {
                if (r > 0) out.append(' ');
                out.append(Palette.hex(colours.get(i)[r]));
            }
            out.append('\n');
        }
        return out.toString();
    }
}
