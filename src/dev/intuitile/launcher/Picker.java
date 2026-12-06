package dev.intuitile.launcher;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Wheel and sliders for one colour of the theme, with a live sample. */
final class Picker extends LinearLayout {
    private final Theme theme;
    private final int role;
    private final TextView sample;
    private final ColorWheel wheel;
    private final SeekBar saturation, brightness, contrast;
    private final float[] hsv = new float[3];
    private float stretch = 1;
    private android.widget.EditText hex;
    private boolean writing;

    Picker(Context c, Theme theme, int role) {
        this(c, theme, role, theme.colour(role));
    }

    Picker(Context c, Theme theme, int role, int start) {
        super(c);
        this.theme = theme;
        this.role = role;
        setOrientation(VERTICAL);
        setPadding(theme.dp(12), 0, theme.dp(12), 0);
        Color.colorToHSV(start, hsv);

        sample = text("");
        sample.setGravity(Gravity.CENTER);
        addView(sample, new LayoutParams(-1, theme.dp(56)));
        wheel = new ColorWheel(c);
        addView(wheel, new LayoutParams(-1, theme.dp(180)));
        saturation = slider("saturation");
        brightness = slider("brightness");
        contrast = slider("contrast");

        LinearLayout line = new LinearLayout(c);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(text("hex: "));
        hex = new android.widget.EditText(c);
        hex.setTypeface(theme.mono);
        hex.setTextSize(16);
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
                // only a whole value: a half typed one must not move the wheel
                if (!typed.toString().trim().matches("#?[0-9a-fA-F]{6}")) return;
                Integer colour = Palette.parse(typed.toString().trim());
                if (colour == null) return;
                Color.colorToHSV(colour, hsv);
                stretch = 1;
                contrast.show(0.5f);
                draw();
            }
        });
        line.addView(hex, new LayoutParams(0, -2, 1));
        addView(line);

        wheel.listener = (h, s) -> {
            hex.clearFocus();
            hsv[0] = h;
            hsv[1] = s;
            draw();
        };
        saturation.listener = f -> {
            hex.clearFocus();
            hsv[1] = f;
            draw();
        };
        brightness.listener = f -> {
            hex.clearFocus();
            hsv[2] = f;
            draw();
        };
        contrast.listener = f -> { // middle is unchanged
            hex.clearFocus();
            stretch = 0.5f + f;
            draw();
        };
        contrast.show(0.5f);
        draw();
    }

    int colour() {
        return Palette.contrast(Color.HSVToColor(hsv), stretch);
    }

    private void draw() {
        int colour = colour();
        // not while it is being typed in, or the cursor would jump
        if (!hex.hasFocus()) {
            writing = true;
            hex.setText(Palette.hex(colour));
            writing = false;
        }
        wheel.show(hsv[0], hsv[1]);
        saturation.show(hsv[1]);
        brightness.show(hsv[2]);
        // sample the pair that will actually be seen together
        int back = role == 0 ? colour : theme.bg;
        int front = role == 0 ? theme.fg : colour;
        sample.setBackgroundColor(back);
        sample.setTextColor(front);
        sample.setText(Palette.hex(colour) + "   contrast "
                + String.format(java.util.Locale.ROOT, "%.1f:1", Palette.ratio(back, front)));
    }

    private SeekBar slider(String name) {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(text(name), new LayoutParams(theme.dp(96), -2));
        int[] ends = theme.barColours();
        SeekBar bar = new SeekBar(getContext(), ends[0], ends[1]);
        bar.live = true;
        row.addView(bar, new LayoutParams(0, theme.dp(40), 1));
        addView(row);
        return bar;
    }

    private TextView text(String s) {
        TextView v = new TextView(getContext());
        v.setText(s);
        v.setTypeface(theme.mono);
        v.setTextSize(13);
        v.setTextColor(theme.fg);
        return v;
    }
}
