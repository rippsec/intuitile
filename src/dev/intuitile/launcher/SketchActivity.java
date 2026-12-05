package dev.intuitile.launcher;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** The full screen sketch pad. The sketch is kept as it is drawn. */
public final class SketchActivity extends Activity {
    private static final int EXPORT = 1;
    private static final String[] SIZES = {"S", "M", "L"};
    private static final float[] WIDTHS = {0.004f, 0.008f, 0.016f};

    private Theme theme;
    private SketchView pad;
    private TextView toolButton, eraserButton, sizeButton, colourButton;
    private int size = 1, colour;

    private static File file(Context c) {
        return new File(c.getFilesDir(), "sketch.txt");
    }

    /** The stored sketch, or an empty one. */
    static Drawing load(Context c) {
        try (InputStream in = new FileInputStream(file(c))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            return Drawing.parse(out.toString("UTF-8"));
        } catch (IOException none) {
            return new Drawing();
        }
    }

    static void store(Context c, Drawing drawing) {
        try (OutputStream out = new FileOutputStream(file(c))) {
            out.write(drawing.text().getBytes("UTF-8"));
        } catch (IOException e) {
            Toast.makeText(c, "Sketch not saved: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void save() {
        store(this, pad.drawing);
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        theme = new Theme(this);
        getWindow().setStatusBarColor(theme.bg);
        getWindow().setNavigationBarColor(theme.bg);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(theme.bg);

        pad = new SketchView(this, theme);
        pad.drawing = load(this);
        pad.tool = Drawing.PEN;
        pad.width = WIDTHS[size];
        pad.changed = this::save;

        LinearLayout tools = bar();
        String[] shape = {Drawing.PEN};
        Runnable picked = () -> {
            boolean erasing = pad.tool.equals(Drawing.ERASE);
            toolButton.setText(SketchView.icon(shape[0]));
            toolButton.setContentDescription("Drawing tool: " + shape[0]);
            theme.mark(toolButton, !erasing);
            theme.mark(eraserButton, erasing);
        };
        toolButton = button(tools, SketchView.icon(Drawing.PEN), "Drawing tool", v -> {
            if (!pad.tool.equals(Drawing.ERASE)) {
                int at = java.util.Arrays.asList(Drawing.TOOLS).indexOf(shape[0]);
                shape[0] = Drawing.TOOLS[(at + 1) % (Drawing.TOOLS.length - 1)];
            }
            pad.tool = shape[0];
            picked.run();
        });
        eraserButton = button(tools, SketchView.icon(Drawing.ERASE), "Eraser", v -> {
            pad.tool = Drawing.ERASE;
            picked.run();
        });
        picked.run();
        button(tools, Format.glyph(984396), "Undo", v -> change(pad.drawing::undo));
        button(tools, Format.glyph(984142), "Redo", v -> change(pad.drawing::redo));
        sizeButton = button(tools, Format.glyph(984521) + " " + SIZES[size], "Line thickness", v -> {
            size = (size + 1) % SIZES.length;
            pad.width = WIDTHS[size];
            sizeButton.setText(Format.glyph(984521) + " " + SIZES[size]);
        });
        colourButton = button(tools, Format.glyph(984024), "Color", v -> {
            int[] choice = {theme.fg, theme.accent, 0xffff5f5f, 0xff5fd75f, 0xff5fafff, 0xffffd75f};
            colour = (colour + 1) % choice.length;
            pad.colour = choice[colour];
            colourButton.setTextColor(pad.colour);
        });
        root.addView(tools);
        View line = new View(this);
        line.setBackgroundColor(theme.line);
        root.addView(line, new LinearLayout.LayoutParams(-1, theme.dp(1)));
        root.addView(pad, new LinearLayout.LayoutParams(-1, 0, 1));
        View under = new View(this);
        under.setBackgroundColor(theme.line);
        root.addView(under, new LinearLayout.LayoutParams(-1, theme.dp(1)));

        LinearLayout actions = bar();
        button(actions, Format.glyph(983476), "Clear", v -> new Tui(this, theme, "Clear the sketch?")
                .item("yes, clear it", () -> change(() -> {
                    while (!pad.drawing.strokes.isEmpty()) pad.drawing.undo();
                }))
                .item("< back", () -> {})
                .show());
        Notebook notebook = new Notebook(this, theme, new Notebook.Page() {
            @Override public Drawing get() { return pad.drawing; }
            @Override public void set(Drawing drawing) {
                change(() -> pad.drawing = drawing);
            }
        });
        button(actions, Format.glyph(983443), "Save to notebook", v -> notebook.save());
        button(actions, Format.glyph(985134), "Open notebook", v -> notebook.open());
        button(actions, Format.glyph(985462), "Save PNG", v -> export());
        button(actions, Format.glyph(983340), "Done", v -> finish());
        root.addView(actions);
        setContentView(root);
    }

    private void change(Runnable edit) {
        edit.run();
        pad.invalidate();
        save();
    }

    /** Android's file window decides where the picture goes: no storage permission. */
    private void export() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("image/png").putExtra(Intent.EXTRA_TITLE, "sketch.png");
        try {
            startActivityForResult(i, EXPORT);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No file window on this phone", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (request != EXPORT || result != RESULT_OK || data == null) return;
        Bitmap picture = Bitmap.createBitmap(Math.max(1, pad.getWidth()),
                Math.max(1, pad.getHeight()), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(picture);
        canvas.drawColor(theme.bg);
        pad.paint(canvas, pad.getWidth());
        try (OutputStream out = getContentResolver().openOutputStream(data.getData())) {
            if (!picture.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new IOException("write failed");
            Toast.makeText(this, "Picture saved", Toast.LENGTH_SHORT).show();
        } catch (IOException | SecurityException e) {
            Toast.makeText(this, "Not saved: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private LinearLayout bar() {
        LinearLayout v = new LinearLayout(this);
        v.setPadding(theme.dp(4), theme.dp(4), theme.dp(4), theme.dp(4));
        return v;
    }

    private TextView button(LinearLayout bar, String text, String description,
            View.OnClickListener action) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTypeface(theme.icons);
        v.setContentDescription(description);
        v.setTextSize(20);
        v.setTextColor(theme.fg);
        v.setGravity(Gravity.CENTER);
        v.setBackground(theme.pressable());
        v.setOnClickListener(action);
        bar.addView(v, new LinearLayout.LayoutParams(0, theme.dp(48), 1));
        return v;
    }
}
