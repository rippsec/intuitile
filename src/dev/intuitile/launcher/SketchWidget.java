package dev.intuitile.launcher;

import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The sketch pad as it sits in a space: two rows of buttons over the drawing. */
final class SketchWidget {
    private final Main activity;
    private final Theme theme;

    SketchWidget(Main activity, Theme theme) {
        this.activity = activity;
        this.theme = theme;
    }

    /** A look at the sketch; tap to draw. */
    View build() {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        Drawable frame = theme.widgetBox();
        box.setBackground(frame != null ? frame : theme.panel());
        SketchView pad = new SketchView(activity, theme);
        activity.preview = pad;
        pad.tool = Drawing.PEN;
        pad.changed = () -> SketchActivity.store(activity, pad.drawing);
        pad.setContentDescription("Sketch");

        LinearLayout tools = new LinearLayout(activity);
        // the shape button cycles through what draws; the eraser has its own
        String[] shape = {Drawing.PEN};
        TextView tool = tool(tools, SketchView.icon(Drawing.PEN), "Drawing tool: pen");
        TextView eraser = tool(tools, SketchView.icon(Drawing.ERASE), "Eraser");
        Runnable picked = () -> {
            boolean erasing = pad.tool.equals(Drawing.ERASE);
            tool.setText(SketchView.icon(shape[0]));
            tool.setContentDescription("Drawing tool: " + shape[0]);
            theme.mark(tool, !erasing);
            theme.mark(eraser, erasing);
        };
        tool.setOnClickListener(v -> {
            // coming from the eraser only returns to the shape; otherwise the next one
            if (!pad.tool.equals(Drawing.ERASE)) {
                int at = java.util.Arrays.asList(Drawing.TOOLS).indexOf(shape[0]);
                shape[0] = Drawing.TOOLS[(at + 1) % (Drawing.TOOLS.length - 1)];
            }
            pad.tool = shape[0];
            picked.run();
        });
        eraser.setOnClickListener(v -> {
            pad.tool = Drawing.ERASE;
            picked.run();
        });
        picked.run();
        tool(tools, Format.glyph(984396), "Undo").setOnClickListener(v -> {
            pad.drawing.undo();
            pad.invalidate();
            pad.changed.run();
        });
        TextView redo = tool(tools, Format.glyph(984142), "Redo");
        redo.setOnClickListener(v -> {
            pad.drawing.redo();
            pad.invalidate();
            pad.changed.run();
        });
        View[] editing = {tool, eraser, tools.getChildAt(2), redo};
        LinearLayout.LayoutParams canvas = new LinearLayout.LayoutParams(-1, height(activity, theme));
        LinearLayout book = new LinearLayout(activity);
        TextView lock = tool(book, "", "Lock");
        Runnable locking = () -> {
            pad.locked = theme.prefs.getBoolean("sketchLocked", true);
            lock.setText(Format.glyph(pad.locked ? 983870 : 987078));
            lock.setContentDescription(pad.locked ? "Unlock drawing" : "Lock drawing");
            theme.mark(lock, pad.locked);
            // locked means read only: no drawing, erasing, undo or redo
            for (View button : editing) {
                button.setEnabled(!pad.locked);
                button.setAlpha(pad.locked ? 0.3f : 1f);
            }
        };
        lock.setOnClickListener(v -> {
            theme.prefs.edit().putBoolean("sketchLocked", !pad.locked).apply();
            locking.run();
        });
        locking.run();
        Notebook notebook = new Notebook(activity, theme, new Notebook.Page() {
            @Override public Drawing get() { return pad.drawing; }
            @Override public void set(Drawing drawing) {
                pad.drawing = drawing;
                pad.invalidate();
                pad.changed.run();
            }
        });
        tool(book, Format.glyph(983443), "Save to notebook").setOnClickListener(v -> notebook.save());
        tool(book, Format.glyph(985134), "Open notebook").setOnClickListener(v -> notebook.open());
        tool(book, Format.glyph(983699), "Full screen").setOnClickListener(v -> {
            activity.stayHere();
            activity.startActivity(new Intent(activity, SketchActivity.class));
        });
        box.addView(tools);
        box.addView(book);
        View rule = new View(activity);
        rule.setBackgroundColor(theme.frame);
        box.addView(rule, new LinearLayout.LayoutParams(-1, theme.stroke));
        theme.line(rule);
        box.addView(pad, canvas);
        return box;
    }

    static int height(Main activity, Theme theme) {
        return theme.prefs.getInt("sketchHeight", activity.dp(220));
    }

    private TextView tool(LinearLayout bar, String label, String description) {
        TextView v = activity.text(label, 20, theme.fg);
        v.setTypeface(theme.icons);
        v.setGravity(Gravity.CENTER);
        v.setBackground(theme.pressable());
        v.setContentDescription(description);
        bar.addView(v, new LinearLayout.LayoutParams(0, activity.dp(40), 1));
        return v;
    }
}
