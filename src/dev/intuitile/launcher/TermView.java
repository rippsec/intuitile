package dev.intuitile.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Editable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import java.nio.charset.StandardCharsets;

/**
 * Draws a session's screen in the theme's colours and font, and turns typing into
 * the bytes a terminal sends. Up and down drags scroll back (or move the cursor in
 * full screen programs); sideways drags are left to the spaces.
 */
final class TermView extends View {
    private static final int[] DARK = {0x4d4d4d, 0xff6b6b, 0x8fd17f, 0xf0c674, 0x81a2be, 0xc397d8, 0x70c0b1, 0xd0d0d0,
            0x808080, 0xff8f8f, 0xb5e8a3, 0xffe08a, 0xa3c4f0, 0xdcb8f0, 0x9de0d6, 0xffffff};
    private static final int[] LIGHT = {0x000000, 0xc62828, 0x2e7d32, 0x8d6e00, 0x1f4fa0, 0x8e24aa, 0x00838f, 0x707070,
            0x505050, 0xe53935, 0x43a047, 0xa07800, 0x1e88e5, 0xab47bc, 0x0097a7, 0x9e9e9e};

    private final Theme theme;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint();
    private final int[] palette = new int[256];
    private Terminal term;
    private float cellW, cellH, ascent;
    /** Lines scrolled back into history; 0 shows the live screen. */
    private int back;
    private float dragged;
    private boolean ctrl, alt;
    /** Told when ctrl or alt is used up, so the key row can show it. */
    Runnable modifiers;
    /** A long press: the session's menu. */
    Runnable menu;
    /** Just before the keyboard is asked for: a small tile goes full screen. */
    Runnable beforeKeyboard;
    private final GestureDetector gestures;
    private final int slop;
    private float downX, downY;
    private boolean decided, vertical;

    TermView(Context c, Theme theme) {
        super(c);
        this.theme = theme;
        setFocusable(true);
        setFocusableInTouchMode(true);
        paint.setTypeface(theme.mono);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        int[] base = Palette.light(theme.bg) ? LIGHT : DARK;
        for (int i = 0; i < 16; i++) palette[i] = 0xff000000 | base[i];
        int[] level = {0, 95, 135, 175, 215, 255};
        for (int i = 16; i < 232; i++) {
            int n = i - 16;
            palette[i] = 0xff000000 | level[n / 36] << 16 | level[n / 6 % 6] << 8 | level[n % 6];
        }
        for (int i = 232; i < 256; i++) {
            int g = 8 + 10 * (i - 232);
            palette[i] = 0xff000000 | g << 16 | g << 8 | g;
        }
        textSize(theme.prefs.getInt("termText", 12));
        theme.restyle.add(() -> textSize(theme.prefs.getInt("termText", 12))); // the settings' stepper is live
        gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                if (term != null && term.ended) {
                    term.done();
                    return true;
                }
                showKeyboard();
                return true;
            }
            @Override public void onLongPress(MotionEvent e) {
                if (!decided && menu != null) menu.run();
            }
        });
    }

    void textSize(int sp) {
        paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, getResources().getDisplayMetrics()));
        Paint.FontMetrics m = paint.getFontMetrics();
        cellW = paint.measureText("M");
        cellH = (float) Math.ceil(m.descent - m.ascent);
        ascent = -m.ascent;
        fit();
        invalidate();
    }

    void attach(Terminal t) {
        term = t;
        back = 0;
        t.changed = () -> {
            back = 0; // new output brings the live screen back
            invalidate();
        };
        fit();
        invalidate();
    }

    void showKeyboard() {
        if (beforeKeyboard != null) beforeKeyboard.run();
        requestFocus();
        InputMethodManager m = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        m.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT);
    }

    void toggleKeyboard() {
        InputMethodManager m = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (hasFocus() && getRootWindowInsetsBottom() > 0) {
            m.hideSoftInputFromWindow(getWindowToken(), 0);
        } else {
            showKeyboard();
        }
    }

    private int getRootWindowInsetsBottom() {
        if (android.os.Build.VERSION.SDK_INT < 23 || getRootWindowInsets() == null) return 0;
        return getRootWindowInsets().getSystemWindowInsetBottom() > theme.dp(120) ? 1 : 0;
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        fit();
    }

    private void fit() {
        if (term == null || getWidth() == 0 || cellW <= 0) return;
        int cols = Math.max(10, (int) ((getWidth() - getPaddingLeft() - getPaddingRight()) / cellW));
        int rows = Math.max(3, (int) ((getHeight() - getPaddingTop() - getPaddingBottom()) / cellH));
        term.resize(cols, rows);
    }

    // ---- drawing ----

    private int colour(int c, boolean foreground) {
        if (c == 0) return foreground ? theme.fg : 0;
        if ((c & Screen.TRUE) != 0) return 0xff000000 | (c & 0xffffff);
        return palette[(c - 1) & 0xff];
    }

    @Override protected void onDraw(Canvas canvas) {
        if (term == null) return;
        Screen s = term.screen;
        float left = getPaddingLeft(), top = getPaddingTop();
        int history = s.altShown ? 0 : s.history.size();
        back = Math.min(back, history);
        char[] one = new char[2];
        for (int r = 0; r < s.rows; r++) {
            int index = history - back + r;
            Screen.Line line = index < history ? s.history.get(index) : s.line(index - history);
            float y = top + r * cellH;
            int cols = Math.min(s.cols, line.text.length);
            for (int c = 0; c < cols; c++) {
                int ch = line.text[c];
                if (ch == Screen.WIDE_TAIL) continue;
                long st = line.style[c];
                int a = Screen.attrs(st);
                int fg = colour(Screen.fg(st), true), bg = colour(Screen.bg(st), false);
                if ((a & Screen.BOLD) != 0 && Screen.fg(st) >= 1 && Screen.fg(st) <= 8) fg = palette[Screen.fg(st) + 7];
                boolean inverse = ((a & Screen.INVERSE) != 0) != s.reverse;
                boolean cursor = back == 0 && s.cursorShown && r == s.y && c == s.x;
                if (inverse) {
                    int was = fg;
                    fg = bg == 0 ? (theme.bg | 0xff000000) : bg;
                    bg = was;
                }
                int wide = c + 1 < cols && line.text[c + 1] == Screen.WIDE_TAIL ? 2 : 1;
                float x = left + c * cellW;
                if (cursor) {
                    fill.setColor(theme.fg);
                    if (hasFocus()) {
                        canvas.drawRect(x, y, x + cellW * wide, y + cellH, fill);
                        fg = theme.bg | 0xff000000;
                        bg = 0;
                    } else {
                        fill.setStyle(Paint.Style.STROKE);
                        fill.setStrokeWidth(theme.dp(1));
                        canvas.drawRect(x, y, x + cellW * wide, y + cellH, fill);
                        fill.setStyle(Paint.Style.FILL);
                    }
                }
                if (bg != 0) {
                    fill.setColor(bg);
                    canvas.drawRect(x, y, x + cellW * wide, y + cellH, fill);
                }
                if (ch == ' ' || (a & Screen.HIDDEN) != 0) continue;
                paint.setColor(fg);
                if ((a & Screen.DIM) != 0) paint.setAlpha(150);
                paint.setFakeBoldText((a & Screen.BOLD) != 0);
                paint.setUnderlineText((a & Screen.UNDERLINE) != 0);
                paint.setStrikeThruText((a & Screen.STRIKE) != 0);
                paint.setTextSkewX((a & Screen.ITALIC) != 0 ? -0.2f : 0);
                int n = Character.toChars(ch, one, 0);
                canvas.drawText(one, 0, n, x, y + ascent, paint);
            }
        }
        if (back > 0) {
            paint.setColor(theme.dim);
            paint.setFakeBoldText(false);
            paint.setUnderlineText(false);
            paint.setStrikeThruText(false);
            paint.setTextSkewX(0);
            String where = "[" + back + "/" + history + "]";
            canvas.drawText(where, getWidth() - getPaddingRight() - paint.measureText(where), top + ascent, paint);
        }
    }

    // ---- touch ----

    @Override public boolean onTouchEvent(MotionEvent e) {
        gestures.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                decided = vertical = false;
                dragged = 0;
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = e.getX() - downX, dy = e.getY() - downY;
                if (!decided && Math.hypot(dx, dy) > slop) {
                    decided = true;
                    vertical = Math.abs(dy) > Math.abs(dx);
                    // sideways belongs to the spaces
                    if (!vertical) getParent().requestDisallowInterceptTouchEvent(false);
                }
                if (decided && vertical && term != null) {
                    float step = dy - dragged;
                    int lines = (int) (step / cellH);
                    if (lines != 0) {
                        dragged += lines * cellH;
                        scroll(lines);
                    }
                }
                return true;
            default:
                return true;
        }
    }

    /** A finger moving down by n lines shows older lines. */
    private void scroll(int lines) {
        Screen s = term.screen;
        if (s.altShown) {
            // programs on the alternate screen have no history here: move as arrows would
            String key = s.cursorKey(lines > 0 ? 'A' : 'B');
            StringBuilder all = new StringBuilder();
            for (int i = 0; i < Math.min(Math.abs(lines), 20); i++) all.append(key);
            send(all.toString());
            return;
        }
        back = Math.max(0, Math.min(s.history.size(), back + lines));
        invalidate();
    }

    // ---- keys ----

    void ctrl(boolean on) { ctrl = on; }
    void alt(boolean on) { alt = on; }
    boolean ctrl() { return ctrl; }
    boolean alt() { return alt; }

    /** Sends text as typed, with ctrl or alt from the key row applied once. */
    void typeText(String text) {
        if (term == null) return;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); ) {
            int c = text.codePointAt(i);
            i += Character.charCount(c);
            if (c == '\n') c = '\r';
            if (ctrl) {
                if (c >= 'a' && c <= 'z') c = c - 'a' + 1;
                else if (c >= '@' && c <= '_') c = c - '@';
                else if (c == ' ' || c == '2') c = 0;
                else if (c == '?') c = 0x7f;
            }
            if (alt) out.append('\033');
            out.appendCodePoint(c);
            if (ctrl || alt) {
                ctrl = alt = false;
                if (modifiers != null) modifiers.run();
            }
        }
        send(out.toString());
    }

    void send(String s) {
        if (term == null) return;
        back = 0;
        term.type(s.getBytes(StandardCharsets.UTF_8));
        invalidate();
    }

    /** Keys that are not text. */
    String special(int keyCode) {
        Screen s = term.screen;
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP: return s.cursorKey('A');
            case KeyEvent.KEYCODE_DPAD_DOWN: return s.cursorKey('B');
            case KeyEvent.KEYCODE_DPAD_RIGHT: return s.cursorKey('C');
            case KeyEvent.KEYCODE_DPAD_LEFT: return s.cursorKey('D');
            case KeyEvent.KEYCODE_MOVE_HOME: return s.cursorKey('H');
            case KeyEvent.KEYCODE_MOVE_END: return s.cursorKey('F');
            case KeyEvent.KEYCODE_PAGE_UP: return "\033[5~";
            case KeyEvent.KEYCODE_PAGE_DOWN: return "\033[6~";
            case KeyEvent.KEYCODE_INSERT: return "\033[2~";
            case KeyEvent.KEYCODE_FORWARD_DEL: return "\033[3~";
            case KeyEvent.KEYCODE_DEL: return "\177";
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER: return "\r";
            case KeyEvent.KEYCODE_TAB: return "\t";
            case KeyEvent.KEYCODE_ESCAPE: return "\033";
            default:
                if (keyCode >= KeyEvent.KEYCODE_F1 && keyCode <= KeyEvent.KEYCODE_F12) {
                    String[] f = {"\033OP", "\033OQ", "\033OR", "\033OS", "\033[15~", "\033[17~", "\033[18~",
                            "\033[19~", "\033[20~", "\033[21~", "\033[23~", "\033[24~"};
                    return f[keyCode - KeyEvent.KEYCODE_F1];
                }
                return null;
        }
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent e) {
        if (term == null || keyCode == KeyEvent.KEYCODE_BACK) return super.onKeyDown(keyCode, e);
        String key = special(keyCode);
        if (key != null) {
            if (e.isAltPressed() || alt) key = "\033" + key;
            alt = false;
            send(key);
            return true;
        }
        int meta = e.getMetaState();
        boolean control = e.isCtrlPressed();
        int c = e.getUnicodeChar(meta & ~(KeyEvent.META_CTRL_MASK | KeyEvent.META_ALT_MASK));
        if (c == 0) return super.onKeyDown(keyCode, e);
        if (control) ctrl = true;
        if (e.isAltPressed()) alt = true;
        typeText(new String(Character.toChars(c)));
        return true;
    }

    @Override public boolean onCheckIsTextEditor() {
        return true;
    }

    @Override public InputConnection onCreateInputConnection(EditorInfo info) {
        // no suggestions, no autocorrect: every key goes straight to the program
        info.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        info.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN | EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | EditorInfo.IME_ACTION_NONE;
        return new BaseInputConnection(this, true) {
            private void flush() {
                Editable typed = getEditable();
                String s = typed.toString();
                typed.clear();
                if (!s.isEmpty()) typeText(s);
            }
            @Override public boolean commitText(CharSequence text, int cursor) {
                super.commitText(text, cursor);
                flush();
                return true;
            }
            @Override public boolean finishComposingText() {
                super.finishComposingText();
                flush();
                return true;
            }
            @Override public boolean deleteSurroundingText(int before, int after) {
                Editable typed = getEditable();
                if (typed.length() > 0) return super.deleteSurroundingText(before, after);
                StringBuilder dels = new StringBuilder();
                for (int i = 0; i < Math.max(1, before); i++) dels.append('\177');
                send(dels.toString());
                return true;
            }
        };
    }
}
