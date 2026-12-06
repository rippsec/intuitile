package dev.intuitile.launcher;

public class ScreenTest {
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    static String row(Screen s, int r) { return s.line(r).string().replaceAll(" +$", ""); }

    public static void main(String[] args) {
        StringBuilder replies = new StringBuilder();
        Screen s = new Screen(10, 4, 100, b -> replies.append(new String(b)));
        s.write("hello\r\nworld");
        check(row(s, 0).equals("hello") && row(s, 1).equals("world") && s.x == 5 && s.y == 1, "text and cursor");
        s.write("\033[2;3H\033[K");
        check(row(s, 1).equals("wo"), "erase to end of line");
        s.write("\033[1;31mR\033[0m");
        long st = s.line(1).style[2];
        check(Screen.fg(st) == 2 && (Screen.attrs(st) & Screen.BOLD) != 0, "red bold");
        s.write("\033[38;2;1;2;3mT\033[48;5;200mU");
        check(Screen.fg(s.line(1).style[3]) == (Screen.TRUE | 0x010203), "true colour");
        check(Screen.bg(s.line(1).style[4]) == 201, "256 colour");
        s.write("\033[0m\033[2J\033[H0123456789abc");
        check(row(s, 0).equals("0123456789") && row(s, 1).equals("abc") && s.line(0).wrapped, "wrap");
        s.write("\033[4;1H\n\n");
        check(s.history.size() == 2 && s.history.get(0).string().startsWith("0123456789"), "history");
        s.write("\033[6n");
        check(replies.toString().equals("\033[4;1R"), "cursor report " + replies);
        s.write("\033[?1049h");
        check(row(s, 0).isEmpty() && s.altShown, "alternate screen");
        s.write("alt\033[?1049l");
        check(!s.altShown && s.x == 0 && s.y == 3, "back to main");
        s.write("\033[?1h");
        check(s.cursorKey('A').equals("\033OA"), "application keys");
        s.write("\033]0;my title\007");
        check(s.title.equals("my title"), "title");
        s.write("\033(0qqq\033(B");
        check(row(s, 3).equals("───"), "line drawing");
        s.write("\r\033[K漢x");
        check(s.line(3).text[1] == Screen.WIDE_TAIL && s.x == 3, "wide character");
        byte[] e = "é".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        s.write(new byte[] {e[0]}, 1);
        s.write(new byte[] {e[1]}, 1);
        check(s.line(3).text[3] == 'é', "utf-8 split across writes");
        s.write("\033[1;2r\033[1;1Hone\r\ntwo\r\nthree");
        check(row(s, 0).equals("two") && row(s, 1).equals("three"), "scroll region");
        s.write("\033[r");
        s.resize(6, 2);
        check(s.cols == 6 && s.rows == 2 && s.y <= 1, "smaller");
        s.write("\033[?2004h");
        check(s.paste("a\nb").equals("\033[200~a\rb\033[201~"), "bracketed paste");
        System.out.println("ScreenTest ok");
    }
}
