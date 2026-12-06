package dev.intuitile.launcher;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;

/**
 * A terminal tiled into a space, like a terminal window in a tiling window manager:
 * it lists the saved connections, and a tap opens one right in the tile. It can be
 * made full screen and back. The connection runs inside the launcher, not in Termux.
 */
final class TerminalWidget {
    /** The tile shown full screen, where it came from, and the layer over the spaces. */
    private static View full;
    private static ViewGroup home;
    private static int homeAt;
    private static ViewGroup.LayoutParams homeSize;
    private static FrameLayout layer;
    /** Run when full screen ends, however it ends: the button shows it. */
    private static Runnable left;

    private TerminalWidget() {}

    static boolean is(String widget) {
        return widget.matches("terminal:\\d{1,2}");
    }

    static View build(Main a, Theme t, String widget) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(t.widgetBox());
        box.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));

        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = a.text("", 13, t.dim);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setPadding(a.dp(10), 0, a.dp(6), 0);
        head.addView(title, new LinearLayout.LayoutParams(0, -1, 1));
        TextView keyboard = icon(a, t, 0xF030C, "Keyboard");
        TextView expand = icon(a, t, full == null ? 0xF0293 : 0xF0294, "Full screen");
        TextView close = icon(a, t, 0xF0156, "Disconnect");
        head.addView(keyboard, new LinearLayout.LayoutParams(a.dp(40), -1));
        head.addView(expand, new LinearLayout.LayoutParams(a.dp(40), -1));
        head.addView(close, new LinearLayout.LayoutParams(a.dp(40), -1));
        box.addView(head, new LinearLayout.LayoutParams(-1, a.dp(30)));
        View rule = new View(a);
        rule.setBackgroundColor(t.frame);
        box.addView(rule, new LinearLayout.LayoutParams(-1, t.stroke));
        t.line(rule);

        FrameLayout body = new FrameLayout(a);
        box.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        TermView view = new TermView(a, t);
        view.setPadding(a.dp(6), a.dp(4), a.dp(6), a.dp(4));
        LinearLayout keys = keyRow(a, t, view);
        box.addView(keys, new LinearLayout.LayoutParams(-1, a.dp(36)));

        Runnable icon = () -> expand.setText(Format.glyph(full == box ? 0xF0294 : 0xF0293));
        expand.setOnClickListener(v -> {
            if (full == box) leave();
            else enter(a, t, box, icon);
            icon.run();
            if (full == box && Terminal.OPEN.containsKey(widget)) view.post(view::showKeyboard);
        });
        // a tile too small to type in once the keyboard is up opens full screen; Back returns it
        view.beforeKeyboard = () -> {
            if (full == null && box.getHeight() < a.getResources().getDisplayMetrics().heightPixels * 0.45f) {
                enter(a, t, box, icon);
                icon.run();
            }
        };
        keyboard.setOnClickListener(v -> view.toggleKeyboard());

        Runnable[] show = new Runnable[1];
        show[0] = () -> {
            body.removeAllViews();
            Terminal term = Terminal.OPEN.get(widget);
            boolean on = term != null;
            keys.setVisibility(on ? View.VISIBLE : View.GONE);
            keyboard.setVisibility(on ? View.VISIBLE : View.GONE);
            close.setVisibility(on ? View.VISIBLE : View.GONE);
            if (on) {
                title.setText(term.name);
                body.addView(view, new FrameLayout.LayoutParams(-1, -1));
                view.attach(term);
                Runnable redraw = term.changed;
                term.changed = () -> {
                    redraw.run();
                    String named = term.screen.title;
                    title.setText(named.isEmpty() ? term.name : term.name + ": " + named);
                };
                term.finished = () -> show[0].run();
            } else {
                title.setText("terminal");
                body.addView(list(a, t, widget, view, show[0]), new FrameLayout.LayoutParams(-1, -1));
            }
        };
        close.setOnClickListener(v -> {
            Terminal term = Terminal.OPEN.get(widget);
            if (term != null) term.close();
            a.hideKeyboard();
            show[0].run();
        });
        view.menu = () -> menu(a, t, view, widget, show[0]);
        show[0].run();
        return box;
    }

    private static TextView icon(Main a, Theme t, int glyph, String what) {
        TextView v = a.text(Format.glyph(glyph), 16, t.fg);
        v.setTypeface(t.icons);
        v.setGravity(Gravity.CENTER);
        v.setBackground(t.pressable());
        v.setContentDescription(what);
        return v;
    }

    /** The saved connections that are ssh commands; the others are for Termux. */
    private static View list(Main a, Theme t, String widget, TermView view, Runnable show) {
        ScrollView scroll = new ScrollView(a);
        LinearLayout rows = new LinearLayout(a);
        rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows);
        List<Hosts.Host> all = TermuxWidget.hosts(t);
        for (Hosts.Host h : all) {
            Hosts.Target target = Hosts.ssh(h.command);
            TextView row = a.row();
            row.setTextSize(16);
            row.setMinHeight(a.dp(44));
            row.setPadding(a.dp(16), 0, a.dp(16), 0);
            if (target == null) {
                row.setText(h.name + "  (Termux only)");
                row.setTextColor(t.dim);
            } else {
                row.setText("> " + h.name);
                row.setBackground(t.pressable());
                row.setContentDescription("Connect to " + h.name);
                row.setOnClickListener(v -> {
                    int cols = 80, lines = 24;
                    if (v.getWidth() > 0) {
                        // a first guess at the size; the view sets the real one once laid out
                        cols = Math.max(20, v.getWidth() / a.dp(7));
                        lines = Math.max(5, ((View) v.getParent().getParent()).getHeight() / a.dp(16));
                    }
                    Terminal.start(t.prefs, widget, h, target, cols, lines);
                    show.run();
                    view.post(view::showKeyboard);
                });
            }
            rows.addView(row);
        }
        TextView add = a.row();
        add.setTextSize(16);
        add.setTextColor(t.dim);
        add.setMinHeight(a.dp(44));
        add.setPadding(a.dp(16), 0, a.dp(16), 0);
        add.setText("[+] connections >");
        add.setBackground(t.pressable());
        add.setOnClickListener(v -> new SettingsMenu(a).show("connections:" + widget));
        rows.addView(add);
        return scroll;
    }

    /** ESC, TAB, CTRL, ALT and the keys phone keyboards hide. */
    private static LinearLayout keyRow(Main a, Theme t, TermView view) {
        LinearLayout row = new LinearLayout(a);
        String[][] keys = {{"ESC", "\033"}, {"TAB", "\t"}, {"CTRL", null}, {"ALT", null}, {"-", "-"},
                {"/", "/"}, {"|", "|"}, {"~", "~"}, {"←", "D"}, {"↓", "B"}, {"↑", "A"}, {"→", "C"}};
        TextView[] mods = new TextView[2];
        for (String[] k : keys) {
            TextView key = a.text(k[0], k[0].length() > 1 ? 11 : 15, t.fg);
            key.setGravity(Gravity.CENTER);
            key.setBackground(t.pressable());
            key.setPadding(0, 0, 0, 0);
            if (k[0].equals("CTRL") || k[0].equals("ALT")) {
                boolean isCtrl = k[0].equals("CTRL");
                mods[isCtrl ? 0 : 1] = key;
                key.setOnClickListener(v -> {
                    if (isCtrl) view.ctrl(!view.ctrl());
                    else view.alt(!view.alt());
                    mark(t, mods, view);
                });
            } else if (k[1].length() == 1 && "ABCD".contains(k[1])) {
                char which = k[1].charAt(0);
                repeat(key, () -> view.send(view.alt() ? "\033" + cursor(view, which) : cursor(view, which)));
            } else {
                key.setOnClickListener(v -> view.typeText(k[1]));
            }
            row.addView(key, new LinearLayout.LayoutParams(0, -1, k[0].length() > 1 ? 1.4f : 1));
        }
        view.modifiers = () -> mark(t, mods, view);
        return row;
    }

    private static String cursor(TermView view, char which) {
        return view.special(which == 'A' ? android.view.KeyEvent.KEYCODE_DPAD_UP
                : which == 'B' ? android.view.KeyEvent.KEYCODE_DPAD_DOWN
                : which == 'C' ? android.view.KeyEvent.KEYCODE_DPAD_RIGHT : android.view.KeyEvent.KEYCODE_DPAD_LEFT);
    }

    /** Held arrows repeat, as on a keyboard. */
    private static void repeat(View key, Runnable press) {
        Runnable[] again = new Runnable[1];
        again[0] = () -> {
            press.run();
            key.postDelayed(again[0], 60);
        };
        key.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    v.setPressed(true);
                    press.run();
                    v.postDelayed(again[0], 400);
                    return true;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    v.setPressed(false);
                    v.removeCallbacks(again[0]);
                    return true;
                default:
                    return true;
            }
        });
    }

    private static void mark(Theme t, TextView[] mods, TermView view) {
        boolean[] on = {view.ctrl(), view.alt()};
        for (int i = 0; i < 2; i++) {
            mods[i].setBackground(on[i] ? new android.graphics.drawable.ColorDrawable(t.fg) : t.pressable());
            mods[i].setTextColor(on[i] ? t.bg | 0xff000000 : t.fg);
        }
    }

    /** Holding the terminal: paste, copy, text size, full screen and closing. */
    private static void menu(Main a, Theme t, TermView view, String widget, Runnable show) {
        Terminal term = Terminal.OPEN.get(widget);
        if (term == null) return;
        Tui w = new Tui(a, t, term.name);
        ClipboardManager clip = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
        w.item("paste", () -> {
            ClipData d = clip.getPrimaryClip();
            if (d == null || d.getItemCount() == 0) return;
            CharSequence text = d.getItemAt(0).coerceToText(a);
            if (text != null) view.send(term.screen.paste(text.toString()));
        });
        w.item("copy all text", () -> clip.setPrimaryClip(ClipData.newPlainText("terminal", term.screen.text())));
        w.again("[+] bigger text", () -> size(t, view, 1));
        w.again("[-] smaller text", () -> size(t, view, -1));
        w.item("[x] disconnect", () -> {
            term.close();
            a.hideKeyboard();
            show.run();
        });
        w.item("< back", () -> { });
        a.track(w.atBottom().show());
    }

    private static void size(Theme t, TermView view, int by) {
        int now = Math.max(7, Math.min(24, t.prefs.getInt("termText", 12) + by));
        t.prefs.edit().putInt("termText", now).apply();
        view.textSize(now);
    }

    // ---- full screen ----

    private static void enter(Main a, Theme t, View box, Runnable onLeave) {
        leave();
        left = onLeave;
        ViewGroup content = a.findViewById(android.R.id.content);
        home = (ViewGroup) box.getParent();
        homeAt = home.indexOfChild(box);
        homeSize = box.getLayoutParams();
        home.removeView(box);
        layer = new FrameLayout(a);
        layer.setBackgroundColor(t.bg | 0xff000000);
        int side = t.gap("gapSides");
        layer.setOnApplyWindowInsetsListener((v, insets) -> {
            // clear of the status bar above and the keyboard or navigation below
            v.setPadding(side, insets.getSystemWindowInsetTop() + t.gap("gapTop"), side,
                    insets.getSystemWindowInsetBottom() + t.gap("gapBottom"));
            return insets;
        });
        layer.setClickable(true); // nothing under it reacts
        layer.addView(box, new FrameLayout.LayoutParams(-1, -1));
        full = box;
        content.addView(layer, new FrameLayout.LayoutParams(-1, -1));
        layer.requestApplyInsets();
    }

    /** Puts a full screen terminal back in its tile; false if none was. */
    static boolean leave() {
        if (full == null) return false;
        View box = full;
        full = null;
        layer.removeView(box);
        if (layer.getParent() != null) ((ViewGroup) layer.getParent()).removeView(layer);
        layer = null;
        if (home != null) home.addView(box, Math.min(homeAt, home.getChildCount()), homeSize);
        home = null;
        Runnable after = left;
        left = null;
        if (after != null) after.run();
        return true;
    }

    /** The screen is going away: forget the layer without touching it. */
    static void forget() {
        left = null;
        full = null;
        home = null;
        layer = null;
    }
}
