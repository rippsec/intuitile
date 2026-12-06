package dev.intuitile.launcher;

public class BackupTest {
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    static boolean ok(String file, String key, String type, String value) {
        return Backup.allowed(new Backup.Entry(file, key, type, value));
    }

    public static void main(String[] args) {
        String layout = "home\thome\nwidgets\thome\tclock,pinned\n";
        String text = Backup.HEADER + "\n"
                + Backup.line(new Backup.Entry("ui", "layout", "s", layout)) + "\n"
                + Backup.line(new Backup.Entry("names", "a/b", "s", "back\\slash")) + "\n"
                + "ui\tfont\ts\t../../evil\n"
                + "weather\tcity\ts\tx\n"
                + "garbage\n";
        Backup b = Backup.parse(text);
        check(b.entries.size() == 2 && b.rejected == 3, "accepted and rejected");
        check(b.entries.get(0).value.equals(layout), "tabs and newlines survive");
        check(b.entries.get(1).value.equals("back\\slash"), "backslash survives");
        check(Backup.parse("something else") == null, "not a backup");
        check(Backup.HEADER.equals("intuitile-backup 1"), "new header");
        check(Backup.parse("bspwn-launcher-backup 1\nui\tclock\tz\ttrue\n").entries.size() == 1, "old files");
        check(ok("ui", "shade", "i", "90") && !ok("ui", "shade", "i", "91"), "shade range");
        check(ok("ui", "engine", "s", "app:com.example.ai") && !ok("ui", "engine", "s", "http://x"), "engine");
        check(!ok("ui", "clock", "s", "true") && !ok("pending", "list", "s", "x"), "types and files");
        check(ok("ui", "beside:terminal:1", "z", "true") && ok("ui", "share:clock", "i", "60")
                && !ok("ui", "share:clock", "i", "95") && !ok("ui", "share:clock", "i", "0"), "rows");
        check(ok("ui", "termText", "i", "12") && !ok("ui", "termText", "i", "30"), "terminal text");

        Drawing d = new Drawing();
        Drawing.Stroke s = new Drawing.Stroke(Drawing.BOX, 0xff00ff00, 0.01f);
        s.add(0.1f, 0.1f);
        s.add(0.2f, 0.2f);
        s.add(0.5f, 0.6f);
        check(s.points.size() == 2, "shapes keep two points");
        d.add(s);
        check(Drawing.parse(d.text()).text().equals(d.text()), "drawing round trip");
        d.undo();
        check(d.strokes.isEmpty(), "undo");
        d.redo();
        check(d.strokes.size() == 1 && Drawing.parse("broken line x y\n").strokes.isEmpty(), "redo, damage");
        System.out.println("BackupTest ok");
    }
}
