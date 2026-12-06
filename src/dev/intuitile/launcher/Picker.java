package dev.intuitile.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/**
 * One colour: a square for how vivid and how bright, a bar for the hue, the hex code, and
 * swatches to start from (the theme's colours, the last ones used, the wallpaper picture's).
 */
final class Picker extends LinearLayout {
    private static final int RECENT = 8;
    private final Theme theme;
    private final float[] hsv = new float[3];
    private final Square square;
    private final Hue hue;
    private final android.widget.EditText hex;
    private boolean writing;
    /** Hears every change of the colour. */
    interface Change { void changed(int colour); }
    Change change;

    Picker(Context c, Theme theme, int role) {
        this(c, theme, role, theme.colour(role));
    }

    Picker(Context c, Theme theme, int role, int start) {
        super(c);
        this.theme = theme;
        setOrientation(VERTICAL);
        setPadding(theme.dp(12), 0, theme.dp(12), 0);
        Color.colorToHSV(start, hsv);

        square = new Square(c);
        addView(square, new LayoutParams(-1, theme.dp(170)));
        hue = new Hue(c);
        LayoutParams under = new LayoutParams(-1, theme.dp(30));
        under.topMargin = theme.dp(10);
        addView(hue, under);

        LinearLayout line = new LinearLayout(c);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(text("hex", theme.dim), new LayoutParams(theme.dp(64), -2));
        hex = new android.widget.EditText(c);
        hex.setTypeface(theme.mono);
        hex.setTextSize(16);
        hex.setPadding(theme.dp(10), theme.dp(6), theme.dp(10), theme.dp(6));
        theme.cursor(hex);
        hex.setTextColor(theme.fg);
        hex.setSingleLine(true);
        hex.setContentDescription("Hex color");
        hex.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        hex.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int n) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int n) {}
            @Override public void afterTextChanged(android.text.Editable typed) {
                if (writing) return;
                // only a whole value: a half typed one must not move the square
                if (!typed.toString().trim().matches("#?[0-9a-fA-F]{6}")) return;
                Integer colour = Palette.parse(typed.toString().trim());
                if (colour != null) set(colour);
            }
        });
        line.addView(hex, new LayoutParams(0, -2, 1));
        addView(line);

        List<Integer> mine = new ArrayList<>();
        for (int i = 0; i < Palette.ROLES.length; i++) mine.add(theme.colour(i));
        mine.add(theme.frame);
        swatches("theme", mine);
        swatches("recent", recent(theme));
        int[] picture = Wallpaper.shown(c, theme) ? Wallpaper.colours(c) : null;
        if (picture != null) {
            List<Integer> from = new ArrayList<>();
            for (int colour : picture) from.add(colour);
            swatches("picture", from);
        }
        redraw();
    }

    /** The colour chosen. */
    int colour() {
        return Color.HSVToColor(hsv);
    }

    /** The colour chosen, kept among the recent ones. */
    int take() {
        int colour = colour();
        List<Integer> list = recent(theme);
        list.remove(Integer.valueOf(colour));
        list.add(0, colour);
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < Math.min(RECENT, list.size()); i++) {
            if (i > 0) s.append(',');
            s.append(Palette.hex(list.get(i)));
        }
        theme.prefs.edit().putString("recentColours", s.toString()).apply();
        return colour;
    }

    private static List<Integer> recent(Theme theme) {
        List<Integer> list = new ArrayList<>();
        for (String part : theme.prefs.getString("recentColours", "").split(",")) {
            Integer colour = Palette.parse(part.trim());
            if (colour != null && list.size() < RECENT) list.add(colour | 0xff000000);
        }
        return list;
    }

    private void set(int colour) {
        Color.colorToHSV(colour, hsv);
        redraw();
    }

    private void redraw() {
        int colour = colour();
        // not while it is being typed in, or the cursor would jump
        if (!hex.hasFocus()) {
            writing = true;
            hex.setText(Palette.hex(colour));
            writing = false;
        }
        // the code on its own colour, as nvim shows colour codes
        GradientDrawable back = new GradientDrawable();
        back.setColor(colour);
        back.setCornerRadius(theme.dp(4));
        hex.setBackground(back);
        hex.setTextColor(Palette.light(colour) ? 0xff000000 : 0xffffffff);
        if (change != null) change.changed(colour);
        square.invalidate();
        hue.invalidate();
    }

    private void swatches(String name, List<Integer> colours) {
        if (colours.isEmpty()) return;
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(text(name, theme.dim), new LayoutParams(theme.dp(64), -2));
        int size = theme.dp(26);
        for (int colour : colours) {
            View chip = new View(getContext());
            GradientDrawable box = new GradientDrawable();
            box.setColor(colour);
            box.setStroke(theme.dp(1), theme.dim);
            chip.setBackground(box);
            chip.setContentDescription(Palette.hex(colour));
            chip.setOnClickListener(v -> {
                hex.clearFocus();
                set(colour);
            });
            LayoutParams p = new LayoutParams(size, size);
            p.rightMargin = theme.dp(6);
            row.addView(chip, p);
        }
        LayoutParams p = new LayoutParams(-1, theme.dp(40));
        addView(row, p);
    }

    private TextView text(String s, int colour) {
        TextView v = new TextView(getContext());
        v.setText(s);
        v.setTypeface(theme.mono);
        v.setTextSize(13);
        v.setTextColor(colour);
        return v;
    }

    private void knob(Canvas canvas, float x, float y, float r) {
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(theme.dp(3));
        ring.setColor(0xff000000);
        canvas.drawCircle(x, y, r, ring);
        ring.setStrokeWidth(theme.dp(3) / 2f);
        ring.setColor(0xffffffff);
        canvas.drawCircle(x, y, r, ring);
    }

    /** Left to right: grey to vivid; top to bottom: bright to black. */
    private final class Square extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Square(Context c) {
            super(c);
            setContentDescription("Saturation and brightness");
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            int pure = Color.HSVToColor(new float[] {hsv[0], 1, 1});
            RectF all = new RectF(0, 0, w, h);
            // white to the pure hue, then darkened towards the bottom
            paint.setShader(new LinearGradient(0, 0, w, 0, 0xffffffff, pure, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(all, theme.dp(4), theme.dp(4), paint);
            paint.setShader(new LinearGradient(0, 0, 0, h, 0x00000000, 0xff000000, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(all, theme.dp(4), theme.dp(4), paint);
            paint.setShader(null);
            knob(canvas, hsv[1] * w, (1 - hsv[2]) * h, theme.dp(8));
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            getParent().requestDisallowInterceptTouchEvent(true);
            hex.clearFocus();
            hsv[1] = Math.max(0, Math.min(1, e.getX() / Math.max(1, getWidth())));
            hsv[2] = 1 - Math.max(0, Math.min(1, e.getY() / Math.max(1, getHeight())));
            Picker.this.redraw();
            return true;
        }
    }

    /** The hues, red to red. */
    private final class Hue extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Hue(Context c) {
            super(c);
            setContentDescription("Hue");
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), r = theme.dp(9);
            int[] all = new int[7];
            for (int i = 0; i < all.length; i++) all[i] = Color.HSVToColor(new float[] {i * 60f % 360, 1, 1});
            all[6] = all[0];
            paint.setShader(new LinearGradient(r, 0, w - r, 0, all, null, Shader.TileMode.CLAMP));
            float top = h / 2 - theme.dp(6);
            canvas.drawRoundRect(new RectF(r, top, w - r, top + theme.dp(12)), theme.dp(6), theme.dp(6), paint);
            paint.setShader(null);
            knob(canvas, r + hsv[0] / 360f * (w - 2 * r), h / 2, r);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            getParent().requestDisallowInterceptTouchEvent(true);
            hex.clearFocus();
            float r = theme.dp(9);
            float f = Math.max(0, Math.min(1, (e.getX() - r) / Math.max(1, getWidth() - 2 * r)));
            hsv[0] = Math.min(359.9f, f * 360);
            Picker.this.redraw();
            return true;
        }
    }
}
