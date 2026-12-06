package dev.intuitile.launcher;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The text a terminal shows, worked out from what the shell sends: an xterm subset
 * enough for shells, editors, pagers and top-like programs (cursor moves, erasing,
 * scroll regions, the alternate screen, 16, 256 and true colours). Free of Android classes.
 */
final class Screen {
    /** Answers the terminal owes the program, such as where the cursor is. */
    interface Reply {
        void send(byte[] data);
    }

    // a cell's style: fg (25 bits), bg (25 bits) and attributes; a colour is 0 for the
    // default, 1 + index for the 256 palette, or TRUE | rgb
    static final int TRUE = 1 << 24;
    static final int BOLD = 1, DIM = 2, ITALIC = 4, UNDERLINE = 8, INVERSE = 16, STRIKE = 32, HIDDEN = 64;
    /** The right half of a wide character. */
    static final int WIDE_TAIL = -1;

    static int fg(long style) { return (int) (style & 0x1ffffff); }
    static int bg(long style) { return (int) (style >>> 25 & 0x1ffffff); }
    static int attrs(long style) { return (int) (style >>> 50); }
    static long style(int fg, int bg, int attrs) {
        return (fg & 0x1ffffffL) | (bg & 0x1ffffffL) << 25 | (long) attrs << 50;
    }

    static final class Line {
        int[] text;
        long[] style;
        boolean wrapped;
        Line(int cols, long blank) {
            text = new int[cols];
            style = new long[cols];
            java.util.Arrays.fill(text, ' ');
            java.util.Arrays.fill(style, blank);
        }
        void resize(int cols, long blank) {
            int old = text.length;
            text = java.util.Arrays.copyOf(text, cols);
            style = java.util.Arrays.copyOf(style, cols);
            for (int i = old; i < cols; i++) {
                text[i] = ' ';
                style[i] = blank;
            }
        }
        String string() {
            StringBuilder s = new StringBuilder();
            for (int c : text) if (c != WIDE_TAIL) s.appendCodePoint(c);
            return s.toString();
        }
    }

    private final Reply reply;
    private final int keep;
    int cols, rows;
    private Line[] main, alt, lines;
    /** Lines scrolled off the top of the main screen, oldest first. */
    final List<Line> history = new ArrayList<>();
    int x, y;
    private boolean pendingWrap;
    private int top, bottom; // scroll region, inclusive
    private long pen;
    private boolean[] tabs;

    // modes
    boolean cursorKeys, cursorShown = true, bracketedPaste, altShown, reverse;
    private boolean autowrap = true, origin, insert, newline;
    private boolean lineDrawing0, lineDrawing1, shifted;

    private int savedX, savedY;
    private long savedPen;
    private boolean savedOrigin, savedDrawing;

    /** The window title the program set, if any. */
    String title = "";
    /** Bumped on every change, so that a view knows to draw again. */
    int changes;

    // parser
    private static final int GROUND = 0, ESC = 1, CSI = 2, OSC = 3, CHARSET = 4, IGNORE_STRING = 5, HASH = 6;
    private int state = GROUND;
    private final StringBuilder seq = new StringBuilder();
    private char charsetFor;
    private boolean stringEscape;
    // UTF-8
    private int codePoint, needed;

    Screen(int cols, int rows, int keep, Reply reply) {
        this.cols = Math.max(2, cols);
        this.rows = Math.max(2, rows);
        this.keep = keep;
        this.reply = reply;
        main = blankLines(this.rows);
        alt = blankLines(this.rows);
        lines = main;
        bottom = this.rows - 1;
        resetTabs();
    }

    private Line[] blankLines(int n) {
        Line[] l = new Line[n];
        for (int i = 0; i < n; i++) l[i] = new Line(cols, 0);
        return l;
    }

    private void resetTabs() {
        tabs = new boolean[cols];
        for (int i = 0; i < cols; i += 8) tabs[i] = true;
    }

    /** The line shown at row r, 0 at the top of the screen. */
    Line line(int r) {
        return lines[r];
    }

    /** Text, oldest history first then the screen, for copying. */
    String text() {
        StringBuilder s = new StringBuilder();
        if (!altShown) for (Line l : history) s.append(trimEnd(l.string())).append(l.wrapped ? "" : "\n");
        for (Line l : lines) s.append(trimEnd(l.string())).append(l.wrapped ? "" : "\n");
        return s.toString().replaceAll("\n+$", "\n");
    }

    private static String trimEnd(String s) {
        int end = s.length();
        while (end > 0 && s.charAt(end - 1) == ' ') end--;
        return s.substring(0, end);
    }

    // ---- size ----

    void resize(int newCols, int newRows) {
        newCols = Math.max(2, newCols);
        newRows = Math.max(2, newRows);
        if (newCols == cols && newRows == rows) return;
        main = fit(main, newCols, newRows, true);
        alt = fit(alt, newCols, newRows, false);
        lines = altShown ? alt : main;
        cols = newCols;
        rows = newRows;
        top = 0;
        bottom = rows - 1;
        x = Math.min(x, cols - 1);
        savedX = Math.min(savedX, cols - 1);
        savedY = Math.min(savedY, rows - 1);
        pendingWrap = false;
        resetTabs();
        changes++;
    }

    /** Keeps the cursor's line on screen: lines above it go to history when rows shrink. */
    private Line[] fit(Line[] old, int newCols, int newRows, boolean isMain) {
        for (Line l : old) l.resize(newCols, 0);
        boolean current = (isMain && !altShown) || (!isMain && altShown);
        int cursor = current ? y : 0;
        List<Line> all = new ArrayList<>();
        for (Line l : old) all.add(l);
        // drop empty lines below the cursor first
        while (all.size() > newRows && all.size() - 1 > cursor && blank(all.get(all.size() - 1))) {
            all.remove(all.size() - 1);
        }
        while (all.size() > newRows) {
            Line gone = all.remove(0);
            if (isMain) addHistory(gone);
            cursor--;
        }
        while (all.size() < newRows) all.add(new Line(newCols, 0));
        if (current) y = Math.max(0, Math.min(newRows - 1, cursor));
        return all.toArray(new Line[0]);
    }

    private static boolean blank(Line l) {
        for (int c : l.text) if (c != ' ') return false;
        return true;
    }

    private void addHistory(Line l) {
        history.add(l);
        if (history.size() > keep) history.remove(0);
    }

    // ---- input ----

    void write(byte[] data, int length) {
        for (int i = 0; i < length; i++) {
            int b = data[i] & 0xff;
            if (needed > 0) {
                if ((b & 0xc0) == 0x80) {
                    codePoint = codePoint << 6 | (b & 0x3f);
                    if (--needed == 0) take(codePoint);
                    continue;
                }
                needed = 0;
                take(0xfffd); // a broken sequence, then the byte on its own
            }
            if (b < 0x80) take(b);
            else if ((b & 0xe0) == 0xc0) { codePoint = b & 0x1f; needed = 1; }
            else if ((b & 0xf0) == 0xe0) { codePoint = b & 0x0f; needed = 2; }
            else if ((b & 0xf8) == 0xf0) { codePoint = b & 0x07; needed = 3; }
            else take(0xfffd);
        }
        changes++;
    }

    void write(String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        write(b, b.length);
    }

    private void take(int c) {
        switch (state) {
            case ESC:
                escape(c);
                return;
            case CSI:
                if (c >= 0x40 && c <= 0x7e) {
                    state = GROUND;
                    csi((char) c);
                } else if (c == 0x1b) {
                    state = ESC;
                } else if (c >= 0x20) {
                    seq.append((char) c);
                } else {
                    control(c); // controls work inside a sequence too
                }
                return;
            case OSC:
            case IGNORE_STRING:
                if (c == 7 || (stringEscape && c == '\\')) {
                    if (state == OSC) osc(seq.toString());
                    state = GROUND;
                } else if (c == 0x1b) {
                    stringEscape = true;
                } else {
                    stringEscape = false;
                    if (state == OSC && seq.length() < 4096) seq.appendCodePoint(c);
                }
                return;
            case CHARSET:
                boolean drawing = c == '0';
                if (charsetFor == '(') lineDrawing0 = drawing;
                else if (charsetFor == ')') lineDrawing1 = drawing;
                state = GROUND;
                return;
            case HASH:
                if (c == '8') { // fill with E, for alignment tests
                    for (Line l : lines) for (int i = 0; i < cols; i++) { l.text[i] = 'E'; l.style[i] = 0; }
                }
                state = GROUND;
                return;
            default:
                if (c < 0x20 || c == 0x7f) control(c);
                else print(c);
        }
    }

    private void control(int c) {
        switch (c) {
            case 0x1b:
                state = ESC;
                seq.setLength(0);
                break;
            case '\r':
                x = 0;
                pendingWrap = false;
                break;
            case '\n':
            case 0x0b:
            case 0x0c:
                lineFeed();
                if (newline) x = 0;
                break;
            case '\b':
                if (pendingWrap) pendingWrap = false;
                else if (x > 0) x--;
                break;
            case '\t':
                x = nextTab(x);
                pendingWrap = false;
                break;
            case 0x0e:
                shifted = true;
                break;
            case 0x0f:
                shifted = false;
                break;
            default:
                // bell and the rest: nothing to show
        }
    }

    private int nextTab(int from) {
        for (int i = from + 1; i < cols; i++) if (tabs[i]) return i;
        return cols - 1;
    }

    private void escape(int c) {
        state = GROUND;
        switch (c) {
            case '[':
                state = CSI;
                seq.setLength(0);
                break;
            case ']':
                state = OSC;
                seq.setLength(0);
                stringEscape = false;
                break;
            case 'P': case 'X': case '^': case '_':
                state = IGNORE_STRING;
                stringEscape = false;
                break;
            case '(': case ')': case '*': case '+':
                charsetFor = (char) c;
                state = CHARSET;
                break;
            case '#':
                state = HASH;
                break;
            case '7':
                saveCursor();
                break;
            case '8':
                restoreCursor();
                break;
            case 'D':
                lineFeed();
                break;
            case 'E':
                lineFeed();
                x = 0;
                break;
            case 'M':
                reverseIndex();
                break;
            case 'H':
                tabs[x] = true;
                break;
            case 'c':
                reset();
                break;
            default:
                // keypad modes and others: nothing to do
        }
    }

    private void osc(String s) {
        int semi = s.indexOf(';');
        if (semi < 0) return;
        String what = s.substring(0, semi);
        if (what.equals("0") || what.equals("2")) title = s.substring(semi + 1);
    }

    private void reset() {
        pen = 0;
        x = y = 0;
        top = 0;
        bottom = rows - 1;
        autowrap = true;
        origin = insert = newline = cursorKeys = bracketedPaste = reverse = false;
        cursorShown = true;
        lineDrawing0 = lineDrawing1 = shifted = false;
        if (altShown) {
            altShown = false;
            lines = main;
        }
        for (Line l : main) clearLine(l, 0, cols);
        history.clear();
        resetTabs();
        title = "";
    }

    // ---- printing ----

    private static final String DRAWING = "◆▒␉␌␍␊°±␤␋┘┐┌└┼⎺⎻─⎼⎽├┤┴┬│≤≥π≠£·";

    private void print(int c) {
        if ((shifted ? lineDrawing1 : lineDrawing0) && c >= 0x60 && c <= 0x7e) c = DRAWING.charAt(c - 0x60);
        int width = width(c);
        if (width == 0) return; // combining marks are dropped: one cell, one character
        if (pendingWrap && autowrap) {
            lines[y].wrapped = true;
            lineFeed();
            x = 0;
        }
        pendingWrap = false;
        if (width == 2 && x == cols - 1) {
            // no room for both halves: continue on the next line
            if (autowrap) {
                lines[y].text[x] = ' ';
                lines[y].wrapped = true;
                lineFeed();
                x = 0;
            } else {
                return;
            }
        }
        Line l = lines[y];
        if (insert) {
            System.arraycopy(l.text, x, l.text, x + width, cols - x - width);
            System.arraycopy(l.style, x, l.style, x + width, cols - x - width);
        }
        // overwriting half of a wide character clears the other half
        if (l.text[x] == WIDE_TAIL && x > 0) l.text[x - 1] = ' ';
        l.text[x] = c;
        l.style[x] = pen;
        if (width == 2) {
            l.text[x + 1] = WIDE_TAIL;
            l.style[x + 1] = pen;
        } else if (x + 1 < cols && l.text[x + 1] == WIDE_TAIL) {
            l.text[x + 1] = ' ';
        }
        if (x + width >= cols) {
            x = cols - 1;
            pendingWrap = true;
        } else {
            x += width;
        }
    }

    /** Cells a character takes: 0 for combining marks, 2 for East Asian wide ones and emoji. */
    static int width(int c) {
        if (c >= 0x300 && c <= 0x36f || c >= 0x200b && c <= 0x200f || c >= 0xfe00 && c <= 0xfe0f
                || c >= 0x1ab0 && c <= 0x1aff || c >= 0x20d0 && c <= 0x20ff || c == 0x200d) {
            return 0;
        }
        if (c >= 0x1100 && c <= 0x115f || c >= 0x2e80 && c <= 0xa4cf && c != 0x303f
                || c >= 0xac00 && c <= 0xd7a3 || c >= 0xf900 && c <= 0xfaff || c >= 0xfe30 && c <= 0xfe4f
                || c >= 0xff00 && c <= 0xff60 || c >= 0xffe0 && c <= 0xffe6
                || c >= 0x1f300 && c <= 0x1f64f || c >= 0x1f900 && c <= 0x1f9ff
                || c >= 0x20000 && c <= 0x3fffd) {
            return 2;
        }
        return 1;
    }

    // ---- moving and scrolling ----

    private void lineFeed() {
        if (y == bottom) scrollUp(top, bottom, 1);
        else if (y < rows - 1) y++;
    }

    private void reverseIndex() {
        if (y == top) scrollDown(top, bottom, 1);
        else if (y > 0) y--;
    }

    private long blankStyle() {
        // erased cells keep the background colour, as xterm does
        return style(0, bg(pen), 0);
    }

    private void scrollUp(int from, int to, int n) {
        n = Math.min(n, to - from + 1);
        for (int i = 0; i < n; i++) {
            Line gone = lines[from];
            if (from == 0 && lines == main) {
                addHistory(gone);
                gone = new Line(cols, 0);
            }
            System.arraycopy(lines, from + 1, lines, from, to - from);
            clearLine(gone, 0, cols);
            gone.wrapped = false;
            lines[to] = gone;
        }
    }

    private void scrollDown(int from, int to, int n) {
        n = Math.min(n, to - from + 1);
        for (int i = 0; i < n; i++) {
            Line gone = lines[to];
            System.arraycopy(lines, from, lines, from + 1, to - from);
            clearLine(gone, 0, cols);
            gone.wrapped = false;
            lines[from] = gone;
        }
    }

    private void clearLine(Line l, int from, int to) {
        long blank = blankStyle();
        for (int i = Math.max(0, from); i < Math.min(cols, to); i++) {
            l.text[i] = ' ';
            l.style[i] = blank;
        }
        if (to >= cols) l.wrapped = false;
    }

    private void moveTo(int col, int row) {
        int minRow = origin ? top : 0, maxRow = origin ? bottom : rows - 1;
        x = Math.max(0, Math.min(cols - 1, col));
        y = Math.max(minRow, Math.min(maxRow, row));
        pendingWrap = false;
    }

    private void saveCursor() {
        savedX = x;
        savedY = y;
        savedPen = pen;
        savedOrigin = origin;
        savedDrawing = lineDrawing0;
    }

    private void restoreCursor() {
        x = Math.min(savedX, cols - 1);
        y = Math.min(savedY, rows - 1);
        pen = savedPen;
        origin = savedOrigin;
        lineDrawing0 = savedDrawing;
        pendingWrap = false;
    }

    // ---- control sequences ----

    private int[] params(String body) {
        String[] part = body.split("[;:]", -1);
        int[] p = new int[Math.max(1, part.length)];
        for (int i = 0; i < part.length; i++) {
            try {
                p[i] = part[i].isEmpty() ? 0 : Math.min(9999, Integer.parseInt(part[i]));
            } catch (NumberFormatException e) {
                p[i] = 0;
            }
        }
        return p;
    }

    private static int at(int[] p, int i, int unset) {
        return i < p.length && p[i] != 0 ? p[i] : unset;
    }

    private void csi(char last) {
        String s = seq.toString();
        char lead = s.isEmpty() ? 0 : s.charAt(0);
        boolean privateMode = lead == '?' || lead == '>' || lead == '<' || lead == '=';
        String body = privateMode ? s.substring(1) : s;
        // intermediates such as the space in "CSI 2 SP q"
        String middle = "";
        while (!body.isEmpty() && body.charAt(body.length() - 1) >= 0x20 && body.charAt(body.length() - 1) <= 0x2f) {
            middle = body.charAt(body.length() - 1) + middle;
            body = body.substring(0, body.length() - 1);
        }
        int[] p = params(body);
        int n = at(p, 0, 1);
        if (!middle.isEmpty()) {
            if (middle.equals("!") && last == 'p') softReset();
            return; // cursor shapes and the like
        }
        if (lead == '?') {
            if (last == 'h' || last == 'l') for (int mode : p) privateSet(mode, last == 'h');
            return;
        }
        if (lead == '>') {
            if (last == 'c') reply("\033[>0;10;0c");
            return;
        }
        if (privateMode) return;
        Line l = lines[y];
        switch (last) {
            case '@': // insert blanks
                n = Math.min(n, cols - x);
                System.arraycopy(l.text, x, l.text, x + n, cols - x - n);
                System.arraycopy(l.style, x, l.style, x + n, cols - x - n);
                clearLine(l, x, x + n);
                break;
            case 'A':
                moveTo(x, Math.max(y - n, y >= top ? top : 0));
                break;
            case 'B':
                moveTo(x, Math.min(y + n, y <= bottom ? bottom : rows - 1));
                break;
            case 'C':
            case 'a':
                moveTo(x + n, y);
                break;
            case 'D':
                moveTo(x - n, y);
                break;
            case 'E':
                moveTo(0, y + n);
                break;
            case 'F':
                moveTo(0, y - n);
                break;
            case 'G':
            case '`':
                moveTo(n - 1, y);
                break;
            case 'H':
            case 'f':
                moveTo(at(p, 1, 1) - 1, at(p, 0, 1) - 1 + (origin ? top : 0));
                break;
            case 'I':
                for (int i = 0; i < n; i++) x = nextTab(x);
                break;
            case 'Z':
                for (int i = 0; i < n && x > 0; i++) {
                    x--;
                    while (x > 0 && !tabs[x]) x--;
                }
                break;
            case 'J':
                erase(p[0]);
                break;
            case 'K':
                if (p[0] == 0) clearLine(l, x, cols);
                else if (p[0] == 1) clearLine(l, 0, x + 1);
                else clearLine(l, 0, cols);
                break;
            case 'L':
                if (y >= top && y <= bottom) scrollDown(y, bottom, n);
                break;
            case 'M':
                if (y >= top && y <= bottom) scrollUp(y, bottom, n);
                break;
            case 'P':
                n = Math.min(n, cols - x);
                System.arraycopy(l.text, x + n, l.text, x, cols - x - n);
                System.arraycopy(l.style, x + n, l.style, x, cols - x - n);
                clearLine(l, cols - n, cols);
                break;
            case 'S':
                scrollUp(top, bottom, n);
                break;
            case 'T':
                scrollDown(top, bottom, n);
                break;
            case 'X':
                clearLine(l, x, x + n);
                break;
            case 'b': // repeat the last character
                int previous = x > 0 ? l.text[x - 1] : ' ';
                for (int i = 0; i < Math.min(n, 2000); i++) print(previous);
                break;
            case 'c':
                reply("\033[?62;22c");
                break;
            case 'd':
                moveTo(x, n - 1 + (origin ? top : 0));
                break;
            case 'e':
                moveTo(x, y + n);
                break;
            case 'g':
                if (p[0] == 0) tabs[x] = false;
                else if (p[0] == 3) tabs = new boolean[cols];
                break;
            case 'h':
            case 'l':
                for (int mode : p) {
                    if (mode == 4) insert = last == 'h';
                    if (mode == 20) newline = last == 'h';
                }
                break;
            case 'm':
                sgr(p, body);
                break;
            case 'n':
                if (p[0] == 5) reply("\033[0n");
                if (p[0] == 6) reply("\033[" + (y + 1 - (origin ? top : 0)) + ";" + (x + 1) + "R");
                break;
            case 'r':
                int t = at(p, 0, 1) - 1, b = at(p, 1, rows) - 1;
                if (t < b && b < rows) {
                    top = t;
                    bottom = b;
                    moveTo(0, origin ? top : 0);
                }
                break;
            case 's':
                saveCursor();
                break;
            case 'u':
                restoreCursor();
                break;
            default:
                // window operations and others: nothing to do
        }
    }

    private void erase(int how) {
        if (how == 0) {
            clearLine(lines[y], x, cols);
            for (int i = y + 1; i < rows; i++) clearLine(lines[i], 0, cols);
        } else if (how == 1) {
            clearLine(lines[y], 0, x + 1);
            for (int i = 0; i < y; i++) clearLine(lines[i], 0, cols);
        } else if (how == 2) {
            for (Line l : lines) clearLine(l, 0, cols);
        } else if (how == 3 && lines == main) {
            history.clear();
        }
    }

    private void softReset() {
        cursorShown = true;
        origin = insert = cursorKeys = false;
        autowrap = true;
        top = 0;
        bottom = rows - 1;
        pen = 0;
        lineDrawing0 = lineDrawing1 = shifted = false;
    }

    private void privateSet(int mode, boolean on) {
        switch (mode) {
            case 1:
                cursorKeys = on;
                break;
            case 5:
                reverse = on;
                break;
            case 6:
                origin = on;
                moveTo(0, on ? top : 0);
                break;
            case 7:
                autowrap = on;
                break;
            case 25:
                cursorShown = on;
                break;
            case 47:
            case 1047:
            case 1049:
                if (on == altShown) break;
                if (mode == 1049 && on) saveCursor();
                altShown = on;
                lines = on ? alt : main;
                if (on) for (Line l : alt) clearLine(l, 0, cols);
                if (mode == 1049 && !on) restoreCursor();
                break;
            case 1048:
                if (on) saveCursor();
                else restoreCursor();
                break;
            case 2004:
                bracketedPaste = on;
                break;
            default:
                // mouse reporting and others are not offered
        }
    }

    private void sgr(int[] p, String body) {
        if (body.isEmpty()) {
            pen = 0;
            return;
        }
        int fg = fg(pen), bg = bg(pen), a = attrs(pen);
        for (int i = 0; i < p.length; i++) {
            int v = p[i];
            if (v == 0) { fg = bg = a = 0; }
            else if (v == 1) a |= BOLD;
            else if (v == 2) a |= DIM;
            else if (v == 3) a |= ITALIC;
            else if (v == 4) a |= UNDERLINE;
            else if (v == 7) a |= INVERSE;
            else if (v == 8) a |= HIDDEN;
            else if (v == 9) a |= STRIKE;
            else if (v == 21 || v == 22) a &= ~(BOLD | DIM);
            else if (v == 23) a &= ~ITALIC;
            else if (v == 24) a &= ~UNDERLINE;
            else if (v == 27) a &= ~INVERSE;
            else if (v == 28) a &= ~HIDDEN;
            else if (v == 29) a &= ~STRIKE;
            else if (v >= 30 && v <= 37) fg = 1 + v - 30;
            else if (v == 39) fg = 0;
            else if (v >= 40 && v <= 47) bg = 1 + v - 40;
            else if (v == 49) bg = 0;
            else if (v >= 90 && v <= 97) fg = 1 + 8 + v - 90;
            else if (v >= 100 && v <= 107) bg = 1 + 8 + v - 100;
            else if (v == 38 || v == 48) {
                int colour = -1;
                if (i + 2 < p.length && p[i + 1] == 5) {
                    colour = 1 + Math.min(255, p[i + 2]);
                    i += 2;
                } else if (i + 4 < p.length && p[i + 1] == 2) {
                    colour = TRUE | Math.min(255, p[i + 2]) << 16 | Math.min(255, p[i + 3]) << 8 | Math.min(255, p[i + 4]);
                    i += 4;
                } else {
                    break;
                }
                if (v == 38) fg = colour;
                else bg = colour;
            }
        }
        pen = style(fg, bg, a);
    }

    private void reply(String s) {
        if (reply != null) reply.send(s.getBytes(StandardCharsets.US_ASCII));
    }

    // ---- keys ----

    /** What an arrow (A up, B down, C right, D left), Home (H) or End (F) key sends now. */
    String cursorKey(char which) {
        return (cursorKeys ? "\033O" : "\033[") + which;
    }

    /** Pasted text, marked as pasted when the program asked for that. */
    String paste(String text) {
        String t = text.replace("\r\n", "\r").replace('\n', '\r').replace("\033", "");
        return bracketedPaste ? "\033[200~" + t + "\033[201~" : t;
    }
}
