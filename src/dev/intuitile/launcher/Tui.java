package dev.intuitile.launcher;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** A Turbo C style window: double border, inverted title bar, one command per row. */
final class Tui {
    interface Input { void done(String text); }

    interface Number { void chosen(int value); }

    /** A list that can be rearranged: its entries, their names, and one step up or down. */
    interface Order {
        java.util.List<String> keys();
        String name(String key);
        void move(String key, int by);
        /** Tapping the name. */
        default void tap(String key) {}
        /** Whether rows have an [x]; "remove" then takes one away. */
        default boolean removable() { return false; }
        default void remove(String key) {}
    }

    private final Theme theme;
    private final Context context;
    final Dialog dialog;
    private final LinearLayout rows;
    private final ScrollView scroll;
    private int visible;
    private boolean bottom;
    /** Stays below the rows, however far they scroll. */
    private final LinearLayout footer;
    private TextView backButton;
    private final LinearLayout header;
    /** Rows of the open section, drawn as branches of a tree. */
    private java.util.List<TextView> branch;

    Tui(Context c, Theme theme, String title) {
        context = c;
        this.theme = theme;
        dialog = new Dialog(c);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout frame = new LinearLayout(c);
        frame.setOrientation(LinearLayout.VERTICAL);
        frame.setBackground(border());
        int edge = theme.dp(7);
        frame.setPadding(edge, edge, edge, edge + theme.dp(8));

        TextView bar = label(title, theme.bg);
        bar.setBackgroundColor(theme.fg);
        bar.setGravity(Gravity.CENTER);
        bar.setSingleLine(true);
        frame.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        // breathing room, so the first row is easy to hit
        frame.addView(new View(c), new LinearLayout.LayoutParams(-1, theme.dp(12)));
        // stays above the rows, however far they scroll
        header = new LinearLayout(c);
        header.setOrientation(LinearLayout.VERTICAL);
        frame.addView(header, new LinearLayout.LayoutParams(-1, -2));

        rows = new LinearLayout(c);
        rows.setOrientation(LinearLayout.VERTICAL);
        scroll = new ScrollView(c) {
            @Override protected void onMeasure(int width, int height) {
                // never more than nine rows at once: the rest scroll
                int most = (visible > 0 ? visible : 9) * theme.dp(46);
                int room = MeasureSpec.getMode(height) == MeasureSpec.UNSPECIFIED
                        ? most : Math.min(most, MeasureSpec.getSize(height));
                height = MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST);
                super.onMeasure(width, height);
            }
        };
        scroll.addView(rows);
        // a bar on the right, there for as long as the list has more than fits
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(false);
        scroll.setVerticalScrollbarPosition(View.SCROLLBAR_POSITION_RIGHT);
        scroll.setScrollBarSize(theme.dp(4));
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            scroll.setVerticalScrollbarThumbDrawable(new ColorDrawable(theme.fg));
            scroll.setVerticalScrollbarTrackDrawable(new ColorDrawable(theme.press));
        }
        // or typing Go in a field leaves a grey wash over the rows
        if (android.os.Build.VERSION.SDK_INT >= 26) scroll.setDefaultFocusHighlightEnabled(false);
        // the rows give up height first, so the back button is always on screen
        frame.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        ((LinearLayout.LayoutParams) scroll.getLayoutParams()).height = -2;
        footer = new LinearLayout(c);
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setPadding(0, theme.dp(8), 0, 0);
        frame.addView(footer, new LinearLayout.LayoutParams(-1, -2));
        dialog.setContentView(frame);
    }

    /** "search..." as the first row, so the way to search is plain to see. */
    Tui search(Runnable command) {
        TextView row = label("", theme.dim);
        row.setText(theme.searchHint("search..."));
        row.setBackground(theme.pressable());
        row.setContentDescription("Search settings");
        row.setOnClickListener(v -> {
            dialog.dismiss();
            command.run();
        });
        header.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return this;
    }

    /** A row that runs a command and closes the window. */
    Tui item(String text, Runnable command) {
        if (text.equals("< back") || text.equals("[ back ]")) return back(command);
        return exact(Palette.title(text), command);
    }

    /** The one way out of every window: highlighted like the title, fixed at the bottom. */
    private Tui back(Runnable command) {
        if (backButton != null) footer.removeView(backButton);
        backButton = solid("< Back", command);
        footer.addView(backButton, new LinearLayout.LayoutParams(-1, -2));
        return this;
    }

    /** The window's main action: highlighted like "back", just above it. */
    Tui primary(String text, Runnable command) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = theme.dp(6);
        footer.addView(solid(text, command), 0, p);
        return this;
    }

    private TextView solid(String text, Runnable command) {
        TextView button = label(text, theme.bg);
        button.setGravity(Gravity.CENTER);
        StateListDrawable look = new StateListDrawable();
        look.addState(new int[] {android.R.attr.state_pressed}, new ColorDrawable(theme.dim));
        look.addState(new int[0], new ColorDrawable(theme.fg));
        button.setBackground(look);
        button.setOnClickListener(v -> {
            dialog.dismiss();
            command.run();
        });
        return button;
    }

    /** A number with [-] and [+] beside it; the window stays open. */
    Tui stepper(String name, int start, int step, int least, int most, Number set) {
        int[] now = {start};
        LinearLayout row = new LinearLayout(context);
        row.addView(label(name, theme.fg), new LinearLayout.LayoutParams(0, -2, 1));
        TextView less = label("[-]", theme.fg), value = label(String.valueOf(start), theme.fg),
                more = label("[+]", theme.fg);
        less.setContentDescription("Less " + name);
        more.setContentDescription("More " + name);
        for (TextView b : new TextView[] {less, more}) {
            b.setBackground(theme.pressable());
            b.setOnClickListener(v -> {
                now[0] = Math.max(least, Math.min(most, now[0] + (b == more ? step : -step)));
                value.setText(String.valueOf(now[0]));
                set.chosen(now[0]);
            });
        }
        value.setGravity(Gravity.CENTER);
        value.setMinWidth(theme.dp(48));
        row.addView(less);
        row.addView(value);
        row.addView(more);
        return view(row);
    }

    /** The rows that follow belong to the section above them, until endBranch. */
    Tui branch() {
        endBranch();
        branch = new java.util.ArrayList<>();
        return this;
    }

    Tui endBranch() {
        if (branch == null) return this;
        for (int i = 0; i < branch.size(); i++) {
            TextView row = branch.get(i);
            row.setText((i == branch.size() - 1 ? "  \u2514\u2500 " : "  \u251c\u2500 ") + row.getText());
        }
        branch = null;
        return this;
    }

    /** An item whose text is the user's own: shown as typed. */
    Tui exact(String text, Runnable command) {
        TextView row = label(text, theme.fg);
        if (branch != null) branch.add(row);
        row.setBackground(theme.pressable());
        row.setOnClickListener(v -> {
            dialog.dismiss();
            command.run();
        });
        rows.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return this;
    }

    /** A heading or note: not clickable. */
    Tui note(String text) {
        rows.addView(label(text, theme.dim), new LinearLayout.LayoutParams(-1, -2));
        return this;
    }

    /** Any other control. */
    Tui view(View v) {
        rows.addView(v, new LinearLayout.LayoutParams(-1, -2));
        return this;
    }

    /** A one line text field with an OK row. */
    Tui input(String value, String hint, Input done) {
        EditText field = new EditText(context);
        field.setTypeface(theme.mono);
        field.setTextSize(16);
        field.setTextColor(theme.fg);
        field.setHintTextColor(theme.dim);
        field.setHint(hint);
        field.setText(value);
        field.setSingleLine(true);
        // typing replaces the old value; a tap places the cursor to edit it
        field.setSelectAllOnFocus(true);
        field.post(field::requestFocus);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setOnEditorActionListener((v, action, event) -> {
            dialog.dismiss();
            done.done(field.getText().toString().trim());
            return true;
        });
        rows.addView(field, new LinearLayout.LayoutParams(-1, -2));
        return item("[ OK ]", () -> done.done(field.getText().toString().trim()));
    }

    /** Rows with up and down buttons; the window stays open however often they are tapped. */
    Tui arrange(Order order) {
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        fill(list, order);
        return view(list);
    }

    private void fill(LinearLayout list, Order order) {
        list.removeAllViews();
        java.util.List<String> keys = order.keys();
        for (int i = 0; i < keys.size(); i++) {
            String key = keys.get(i);
            LinearLayout row = new LinearLayout(context);
            TextView name = label(order.name(key), theme.fg);
            name.setSingleLine(true);
            name.setBackground(theme.pressable());
            name.setOnClickListener(v -> {
                order.tap(key);
                if (dialog.isShowing()) fill(list, order);
            });
            row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            if (order.removable()) {
                TextView x = label("[x]", theme.fg);
                x.setBackground(theme.pressable());
                x.setContentDescription("Remove " + order.name(key));
                x.setOnClickListener(v -> {
                    order.remove(key);
                    fill(list, order);
                });
                row.addView(x);
            }
            row.addView(handle(list, row, key, () -> {
                // the order of the rows is the new order: move each into its place
                for (int to = 0; to < list.getChildCount(); to++) {
                    String wanted = (String) list.getChildAt(to).getTag();
                    while (order.keys().indexOf(wanted) > to) order.move(wanted, -1);
                }
                fill(list, order);
            }));
            row.setTag(key);
            list.addView(row);
        }
    }

    /**
     * "=" to drag a row up or down. The rows are reordered on screen as the finger
     * moves; "dropped" then reads the new order from them.
     */
    TextView handle(LinearLayout list, View row, String name, Runnable dropped) {
        TextView grip = label("\u2261", theme.dim);
        grip.setContentDescription("Drag " + name);
        float[] from = {0};
        grip.setOnTouchListener((v, e) -> {
            int action = e.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN) {
                from[0] = e.getRawY();
                grip.getParent().requestDisallowInterceptTouchEvent(true);
                row.setBackgroundColor(theme.press);
            } else if (action == android.view.MotionEvent.ACTION_MOVE) {
                int at = list.indexOfChild(row);
                int by = e.getRawY() - from[0] > row.getHeight() * 0.6f ? 1
                        : from[0] - e.getRawY() > row.getHeight() * 0.6f ? -1 : 0;
                if (by != 0 && at + by >= 0 && at + by < list.getChildCount()) {
                    // move the neighbour, not the row under the finger
                    View other = list.getChildAt(at + by);
                    list.removeView(other);
                    list.addView(other, at);
                    from[0] += by * other.getHeight();
                }
            } else if (action == android.view.MotionEvent.ACTION_UP
                    || action == android.view.MotionEvent.ACTION_CANCEL) {
                row.setBackground(null);
                list.post(dropped);
            }
            return true;
        });
        return grip;
    }

    /** A row that acts and leaves the window open. */
    Tui again(String text, Runnable command) {
        TextView row = label(Palette.title(text), theme.fg);
        if (branch != null) branch.add(row);
        row.setBackground(theme.pressable());
        row.setOnClickListener(v -> command.run());
        rows.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return this;
    }

    /** At most this many rows at once; the rest scroll. */
    Tui limit(int count) {
        visible = count;
        return this;
    }

    /** Scrolls so that the row added last is at the top. */
    Tui revealLast() {
        View row = rows.getChildAt(rows.getChildCount() - 1);
        scroll.post(() -> scroll.scrollTo(0, row.getTop()));
        return this;
    }

    /** Sits at the bottom of the screen and leaves the rest unshaded. */
    Tui atBottom() {
        bottom = true;
        return this;
    }

    Dialog show() {
        endBranch();
        if (backButton == null) back(() -> {}); // nothing before it: back closes
        // Android's Back goes one level up, as "< Back" does, instead of closing all
        dialog.setOnKeyListener((d, key, event) -> {
            if (key != android.view.KeyEvent.KEYCODE_BACK) return false;
            if (event.getAction() == android.view.KeyEvent.ACTION_UP && !event.isCanceled()) {
                backButton.performClick();
            }
            return true;
        });
        if (!theme.animations) dialog.getWindow().setWindowAnimations(0);
        dialog.show();
        Window w = dialog.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(0));
        WindowManager.LayoutParams p = w.getAttributes();
        p.width = Math.round(context.getResources().getDisplayMetrics().widthPixels * 0.84f);
        if (bottom) {
            p.gravity = Gravity.BOTTOM;
            p.y = theme.dp(24);
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        w.setAttributes(p);
        return dialog;
    }

    TextView label(String text, int colour) {
        TextView v = new TextView(context);
        v.setText(text);
        v.setTypeface(theme.mono);
        v.setTextSize(16);
        v.setTextColor(colour);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setMinHeight(theme.dp(46));
        v.setPadding(theme.dp(12), theme.dp(4), theme.dp(12), theme.dp(4));
        return v;
    }

    private Drawable border() {
        Paint fill = new Paint();
        fill.setColor(theme.bg);
        Paint stroke = new Paint();
        stroke.setColor(theme.fg);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(theme.dp(1));
        return new Drawable() {
            @Override public void draw(Canvas canvas) {
                Rect r = getBounds();
                canvas.drawRect(r, fill);
                for (int inset : new int[] {theme.dp(2), theme.dp(5)}) {
                    canvas.drawRect(r.left + inset, r.top + inset,
                            r.right - inset, r.bottom - inset, stroke);
                }
            }
            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(ColorFilter filter) {}
            @Override public int getOpacity() { return PixelFormat.OPAQUE; }
        };
    }
}
