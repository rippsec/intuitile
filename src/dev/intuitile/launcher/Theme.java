package dev.intuitile.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.widget.TextView;
import android.text.SpannableString;
import android.text.TextPaint;
import android.text.style.MetricAffectingSpan;
import android.graphics.drawable.StateListDrawable;

/** The user's look and widget choices, read from preferences. */
final class Theme {
    final SharedPreferences prefs;
    final int bg, fg, dim, line, press;
    /** Frames and divider lines: their own colour (else the theme's) and width. */
    final int frame, stroke;
    /** Off unless asked for: pages and windows then appear at once. */
    final boolean animations;
    static final String[] FONTS = {"atkinson", "jetbrains", "terminus", "tinos", "0xproto", "adwaita"};
    static final String[] BACKINGS = {"none", "fill", "frame", "shadow", "glow"};

    final Typeface mono, icons;
    /** The highlight colour. */
    final int accent;
    private final String backing;
    private final float density;

    Theme(Context c) {
        prefs = c.getSharedPreferences("ui", Context.MODE_PRIVATE);
        int[] colours = new Saved(prefs.getString("saved", "")).colours(name());
        for (int i = 0; i < colours.length; i++) colours[i] = prefs.getInt("colour" + i, colours[i]);
        bg = colours[0];
        fg = colours[1];
        dim = colours[2];
        line = colours[3];
        press = (line & 0x00ffffff) | 0x66000000;
        mono = font(c, prefs.getString("font", FONTS[0]));
        backing = prefs.getString("backing", BACKINGS[0]);
        accent = barColours()[0];
        icons = Typeface.createFromAsset(c.getAssets(), "icons.ttf");
        density = c.getResources().getDisplayMetrics().density;
        animations = prefs.getBoolean("animations", false);
        frame = prefs.getInt("lineColour", line);
        stroke = Math.max(1, dp(prefs.getInt("lineWidth", 1)));
    }

    static Typeface font(Context c, String name) {
        return Typeface.createFromAsset(c.getAssets(),
                name.equals(FONTS[0]) ? "mono.ttf" : "fonts/" + name + ".ttf");
    }

    /** Shadow or glow for a text, if chosen. */
    void style(TextView v) {
        if (backing.equals("shadow")) {
            v.setShadowLayer(dp(2), dp(1), dp(2), Palette.light(fg) ? 0xff000000 : 0xffffffff);
        } else if (backing.equals("glow")) {
            v.setShadowLayer(dp(8), 0, 0, accent);
        }
    }

    /** The widget background colour, with the transparency chosen in Colors. */
    int fill() {
        int percent = prefs.getInt("fillAlpha", backing.equals("frame") ? 60 : 78);
        return (bg & 0x00ffffff) | (Math.round(percent * 2.55f) << 24);
    }

    /** A box to put behind a block of text ("fill" or "frame"), else null. */
    Drawable panel() {
        if (!backing.equals("fill") && !backing.equals("frame")) return null;
        GradientDrawable box = new GradientDrawable();
        box.setColor(fill());
        if (backing.equals("frame")) box.setStroke(stroke, frame);
        return box;
    }

    /** The shade over a whole app list page, without gaps; 0 when no box is chosen. */
    int scrim() {
        if (!backing.equals("fill") && !backing.equals("frame")) return 0;
        return fill();
    }

    /** The box behind a home widget: the text style's fill, a frame, both or neither. */
    Drawable widgetBox() {
        Drawable panel = panel();
        if (!prefs.getBoolean("widgetFrames", false)) return panel;
        GradientDrawable box = panel == null ? new GradientDrawable() : (GradientDrawable) panel;
        box.setStroke(stroke, frame);
        return box;
    }

    /** A hint with the magnifier in front, drawn from the icon font. */
    CharSequence searchHint(String text) {
        SpannableString s = new SpannableString(Format.glyph(983881) + "  " + text);
        s.setSpan(new MetricAffectingSpan() {
            @Override public void updateDrawState(TextPaint p) { p.setTypeface(icons); }
            @Override public void updateMeasureState(TextPaint p) { p.setTypeface(icons); }
        }, 0, Format.glyph(983881).length(), 0);
        return s;
    }

    /** Shows which of two tools is active: inverted, whatever the colours are. */
    void mark(TextView button, boolean active) {
        button.setTextColor(active ? bg : fg);
        button.setBackground(active ? new ColorDrawable(fg) : pressable());
    }

    String name() {
        return prefs.getString("theme", Palette.NAMES[0]);
    }

    /** True when colours were changed and not saved as a theme. */
    boolean modified() {
        int[] base = new Saved(prefs.getString("saved", "")).colours(name());
        for (int i = 0; i < base.length; i++) {
            if (colour(i) != base[i]) return true;
        }
        return false;
    }

    /**
     * Progress and remaining colours of the music bar. Where the lines colour is
     * far more vivid than the text (hackthebox's green), it marks the progress.
     */
    int[] barColours() {
        float[] text = new float[3], lines = new float[3];
        Color.colorToHSV(fg, text);
        Color.colorToHSV(line, lines);
        return lines[1] - text[1] > 0.4f ? new int[] {line, fg} : new int[] {fg, line};
    }

    int colour(int role) {
        return new int[] {bg, fg, dim, line}[role];
    }

    boolean on(String widget) {
        return prefs.getBoolean(widget, true);
    }

    StateListDrawable pressable() {
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[] {android.R.attr.state_pressed}, new ColorDrawable(press));
        return d;
    }

    /** A space around or between widgets, chosen under "gaps"; in pixels. */
    int gap(String which) {
        return dp(prefs.getInt(which, which.equals("gapSides") ? 32 : 12));
    }

    int dp(int v) {
        return Math.round(v * density);
    }
}
