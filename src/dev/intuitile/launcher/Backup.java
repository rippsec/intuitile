package dev.intuitile.launcher;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The export file: plain text, one setting per line. Reading it is strict: only
 * the settings listed here, with values of the expected kind, are accepted. It
 * cannot carry code or anything the launcher would run. Free of Android classes.
 */
final class Backup {
    static final String HEADER = "intuitile-backup 1";
    /** Files exported before the app was renamed. */
    private static final String OLD_HEADER = "bspwn-launcher-backup 1";

    static final class Entry {
        final String file, key, type, value;
        Entry(String file, String key, String type, String value) {
            this.file = file;
            this.key = key;
            this.type = type;
            this.value = value;
        }
    }

    private static final List<String> FLAGS = Arrays.asList("fullscreen", "sliders", "webPage",
            "widgetFrames", "pinnedFrame", "pinnedLines", "listLines", "doubleTap", "notifications",
            "clock", "date", "battery", "weather", "lamp", "dots", "media", "drawerKeyboard", "statusLine",
            "sketchLocked", "clockSeconds", "nextAlarm", "barLine", "animations", "bar:time", "bar:notifications", "bar:ringer",
            "bar:network", "bar:weather", "bar:lamp", "bar:battery", "barText", "bar:camera", "bar:mic",
            "bar:volume", "bar:brightness", "bar:settings", "loopSpaces", "pinnedScrollbar", "menuKeyboard", "bar:spaces", "barFrame", "wallPicture", "swipeApps");

    final List<Entry> entries = new ArrayList<>();
    /** Lines that were not accepted. */
    int rejected;

    private Backup() {}

    static String line(Entry e) {
        return e.file + "\t" + e.key + "\t" + e.type + "\t" + escape(e.value);
    }

    /** Whether this setting may be written to a file or taken from one. */
    static boolean allowed(Entry e) {
        String v = e.value;
        if (e.file.equals("wallpaper")) {
            return e.key.equals("jpg") && e.type.equals("b") && v.matches("[A-Za-z0-9+/=]{1,4000000}");
        }
        if (e.file.equals("names")) {
            return e.type.equals("s") && e.key.length() <= 300 && v.length() <= 80;
        }
        if (e.file.equals("launcher")) {
            if (e.key.equals("allFolded")) return flag(e);
            if (e.key.equals("pins")) return e.type.equals("s") && v.length() <= 20000;
            return e.key.equals("sort") && e.type.equals("s") && v.matches("NAME_AZ|NAME_ZA|DATE|USAGE|RECENT");
        }
        if (!e.file.equals("ui")) return false;
        if (FLAGS.contains(e.key)) return flag(e);
        if (e.key.matches("colour[0-3]|wallColour")) return e.type.equals("i") && v.matches("-?\\d{1,10}");
        if (e.key.matches("size:[a-z :0-9]{1,30}")) return e.type.equals("i") && v.matches("-?\\d{1,4}");
        if (e.key.equals("lineColour")) return e.type.equals("i") && v.matches("-?\\d{1,10}");
        if (e.key.equals("lineWidth")) return e.type.equals("i") && v.matches("[1-9]|1[0-6]");
        if (e.key.matches("gap(Top|Bottom|Sides|Between)")) return e.type.equals("i") && v.matches("\\d{1,2}");
        if (e.key.equals("zones")) return e.type.equals("s") && v.matches("[A-Za-z0-9_+\\-/\n]{0,1000}");
        if (e.key.matches("fillAlpha|shadowAlpha|glowAlpha")) return e.type.equals("i") && v.matches("\\d{1,2}|100");
        if (e.key.matches("shadowColour|glowColour")) return e.type.equals("i") && v.matches("-?\\d{1,10}");
        if (e.key.equals("textScale")) return e.type.equals("i") && v.matches("[7-9][05]|1[0-4][05]|150");
        if (e.key.equals("termText")) return e.type.equals("i") && v.matches("[7-9]|1\\d|2[0-4]");
        if (e.key.equals("pinnedRows")) return e.type.equals("i") && v.matches("[3-9]|10");
        if (e.key.matches("beside:[a-z :0-9]{1,30}")) return flag(e);
        if (e.key.matches("share:[a-z :0-9]{1,30}")) return e.type.equals("i") && v.matches("[1-9]0");
        if (e.key.matches("pad:[a-z :0-9]{1,30}")) return e.type.equals("i") && v.matches("\\d{1,2}");
        if (e.key.equals("sketchHeight")) return e.type.equals("i") && v.matches("\\d{2,4}");
        if (e.key.equals("shade")) return e.type.equals("i") && v.matches("[1-8]?\\d|90");
        if (!e.type.equals("s")) return false;
        switch (e.key) {
            case "theme": return v.length() <= 60;
            case "saved":
            case "layout": return v.length() <= 8000;
            case "order": return v.length() <= 100;
            case "sliderAxis": return v.matches("vertical|horizontal");
            case "weatherShow": return v.matches("icon|both|temp");
            case "weatherUnit": return v.matches("C|F");
            case "barOrder": return v.length() <= 200;
            case "font": return v.matches("atkinson|jetbrains|terminus|tinos|0xproto|adwaita");
            case "backing": return v.matches("none|fill|frame|shadow|glow");
            case "gapMode": return v.matches("uniform|free");
            case "align": return v.matches("fill|centre");
            case "drawer": return v.matches("full|tiled");
            case "icons": return v.matches("off|original|mono|symbols");
            case "marks": return v.matches("star|count|bang|bang count|off");
            case "mediaIcons": return v.matches("symbols|ascii|boxed");
            case "engine": return v.matches("duckduckgo|google|brave|startpage|bing|share|app:[A-Za-z0-9._]{1,150}");
            default: return false;
        }
    }

    private static boolean flag(Entry e) {
        return e.type.equals("z") && (e.value.equals("true") || e.value.equals("false"));
    }

    /** Null if this is not an export file at all. */
    static Backup parse(String text) {
        String[] lines = text.split("\n");
        if (lines.length == 0 || !(lines[0].equals(HEADER) || lines[0].equals(OLD_HEADER))) {
            return null;
        }
        Backup b = new Backup();
        for (int i = 1; i < lines.length; i++) {
            String[] part = lines[i].split("\t", -1);
            Entry e = part.length == 4 ? new Entry(part[0], part[1], part[2], unescape(part[3])) : null;
            if (e != null && allowed(e)) b.entries.add(e);
            else b.rejected++;
        }
        return b;
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t");
    }

    private static String unescape(String s) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char next = s.charAt(++i);
                c = next == 'n' ? '\n' : next == 't' ? '\t' : next;
            }
            out.append(c);
        }
        return out.toString();
    }
}
