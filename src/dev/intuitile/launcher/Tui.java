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
    /** One height for every window, so "<" and ">" stay in one place from window to window. */
    private boolean tall;
    /** Stays below the rows, however far they scroll. */
    private final LinearLayout footer;
    private TextView backButton, nextButton;
    private Runnable backCommand;
    private Runnable nextCommand;
    private final LinearLayout header;
    /** Rows of the open section, drawn as branches of a tree. */
    private java.util.List<View> branch;

    Tui(Context c, Theme theme, String title) {
        context = c;
        this.theme = theme;
        dialog = new Dialog(c);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout frame = new LinearLayout(c) {
            @Override protected void onMeasure(int width, int height) {
                if (tall) {
                    // one height for all, unless the keyboard leaves less room than that
                    int want = Math.round(context.getResources().getDisplayMetrics().heightPixels * 0.74f);
                    if (MeasureSpec.getMode(height) != MeasureSpec.UNSPECIFIED) {
                        want = Math.min(want, MeasureSpec.getSize(height));
                    }
                    height = MeasureSpec.makeMeasureSpec(want, MeasureSpec.EXACTLY);
                }
                super.onMeasure(width, height);
            }
        };
        frame.setOrientation(LinearLayout.VERTICAL);
        frame.setBackground(border());
        int edge = theme.dp(7);
        frame.setPadding(edge, edge, edge, edge + theme.dp(8));

        // the title, and [< | >] for back and forward, in the one inverted bar
        FrameLayout top = new FrameLayout(c);
        top.setBackgroundColor(theme.fg);
        TextView bar = label(title, theme.bg);
        bar.setGravity(Gravity.CENTER);
        bar.setSingleLine(true);
        // room for [< | >] on both sides, so the title stays centred and clear of it
        bar.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.setPadding(theme.dp(92), theme.dp(4), theme.dp(92), theme.dp(4));
        top.addView(bar, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout nav = new LinearLayout(c);
        android.graphics.drawable.GradientDrawable box = new android.graphics.drawable.GradientDrawable();
        box.setStroke(theme.dp(1), theme.bg);
        nav.setBackground(box);
        backButton = arrow(0xF0141, "Back");
        nextButton = arrow(0xF0142, "Next settings");
        View split = new View(c);
        split.setBackgroundColor(theme.bg);
        // fixed heights: a plain view told to match its parent fills the whole window
        nav.addView(backButton, new LinearLayout.LayoutParams(theme.dp(38), theme.dp(30)));
        nav.addView(split, new LinearLayout.LayoutParams(theme.dp(1), theme.dp(30)));
        nav.addView(nextButton, new LinearLayout.LayoutParams(theme.dp(38), theme.dp(30)));
        FrameLayout.LayoutParams left = new FrameLayout.LayoutParams(-2, -2,
                Gravity.LEFT | Gravity.CENTER_VERTICAL);
        left.setMargins(theme.dp(6), 0, 0, 0);
        top.addView(nav, left);
        // [x] on the right closes the window
        LinearLayout end = new LinearLayout(c);
        android.graphics.drawable.GradientDrawable endBox = new android.graphics.drawable.GradientDrawable();
        endBox.setStroke(theme.dp(1), theme.bg);
        end.setBackground(endBox);
        TextView close = arrow(0xF0156, "Close");
        close.setOnClickListener(v -> dialog.dismiss());
        end.addView(close, new LinearLayout.LayoutParams(theme.dp(38), theme.dp(30)));
        FrameLayout.LayoutParams right = new FrameLayout.LayoutParams(-2, -2,
                Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        right.setMargins(0, 0, theme.dp(6), 0);
        top.addView(end, right);
        backButton.setOnClickListener(v -> goBack());
        nextButton.setOnClickListener(v -> goForward());
        frame.addView(top, new LinearLayout.LayoutParams(-1, -2));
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
                if (tall) { // the window decides the height: the rows take what is left
                    super.onMeasure(width, height);
                    return;
                }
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
        footer.setPadding(0, theme.dp(4), 0, 0);
        frame.addView(footer, new LinearLayout.LayoutParams(-1, -2));
        dialog.setContentView(frame);
    }

    /** The keyboard comes up with the window, in the search row, as the app drawer's does. */
    Tui typing() {
        if (searchRow == null) return this;
        typing = true;
        searchRow.post(searchRow::requestFocus);
        return this;
    }

    /** Fills rows matching what was typed in the search row; "close" closes the window. */
    interface Results {
        void fill(String text, LinearLayout into, Runnable close);
    }

    /** Whether the keyboard comes up with the window, for the search row. */
    private boolean typing;
    private EditText searchRow;

    /**
     * "search..." as the first row, so the way to search is plain to see. Typing in it
     * shows the matching settings in place of the window's rows; with the option on, it
     * has the keyboard from the start.
     */
    Tui search(Results results) {
        EditText row = new EditText(context);
        row.setTypeface(theme.mono);
        row.setTextSize(16);
        row.setTextColor(theme.fg);
        row.setHintTextColor(theme.fg);
        row.setHint(theme.searchHint("search..."));
        row.setSingleLine(true);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinHeight(theme.dp(46));
        row.setPadding(theme.dp(12), theme.dp(4), theme.dp(12), theme.dp(4));
        row.setBackground(theme.pressable());
        row.setContentDescription("Search settings");
        row.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        theme.cursor(row);
        // the window's own rows, set aside while results are shown
        java.util.List<View> own = new java.util.ArrayList<>();
        row.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                String text = s.toString().trim();
                if (own.isEmpty() && !text.isEmpty()) {
                    for (int i = 0; i < rows.getChildCount(); i++) own.add(rows.getChildAt(i));
                }
                rows.removeAllViews();
                if (text.isEmpty()) {
                    for (View v : own) rows.addView(v);
                    own.clear();
                } else {
                    results.fill(text, rows, dialog::dismiss);
                }
            }
        });
        row.setOnEditorActionListener((v, action, event) -> {
            // Go: the first match
            if (!own.isEmpty() && rows.getChildCount() > 0) rows.getChildAt(0).performClick();
            return true;
        });
        searchRow = row;
        header.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return this;
    }

    /** A row that runs a command and closes the window. */
    Tui item(String text, Runnable command) {
        if (text.equals("< back") || text.equals("[ back ]")) return back(command);
        return exact(Palette.title(text), command);
    }

    /** Where "<" and Android's Back lead; without it they close the window. */
    private Tui back(Runnable command) {
        backCommand = command;
        return this;
    }

    private TextView arrow(int glyph, String name) {
        TextView v = new TextView(context);
        v.setText(Format.glyph(glyph));
        v.setTypeface(theme.icons);
        v.setTextSize(18);
        v.setTextColor(theme.bg);
        v.setGravity(Gravity.CENTER);
        v.setContentDescription(name);
        StateListDrawable look = new StateListDrawable();
        look.addState(new int[] {android.R.attr.state_pressed}, new ColorDrawable(theme.dim));
        v.setBackground(look);
        return v;
    }

    private void goBack() {
        swap(backCommand);
    }

    /** Set while one window gives way to the next: neither fades, so nothing behind shows. */
    private static boolean swapping;

    /** Opens the next window first and then closes this one, so there is no moment without either. */
    private void swap(Runnable command) {
        if (command == null) {
            dialog.dismiss();
            return;
        }
        swapping = true;
        try {
            command.run();
        } finally {
            swapping = false;
        }
        dialog.getWindow().setWindowAnimations(0);
        dialog.dismiss();
    }

    /** ">": the next window in a fixed order; dimmed where there is none. */
    Tui next(Runnable command) {
        nextCommand = command;
        return this;
    }

    private void goForward() {
        if (nextCommand == null) return;
        swap(nextCommand);
    }

    /** The window's main action: a row like the others, kept in view below them. */
    Tui primary(String text, Runnable command) {
        View row = row(Palette.title(text), () -> {
            dialog.dismiss();
            command.run();
        });
        if (row instanceof TextView) primaryRow = (TextView) row;
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = theme.dp(6);
        footer.addView(row, 0, p);
        return this;
    }

    /** The main action's row, once there is one: a window may draw it in its own way. */
    TextView primaryRow;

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

    /** A section's rows are set in by a tab. */
    Tui endBranch() {
        if (branch == null) return this;
        for (View row : branch) {
            row.setPadding(row.getPaddingLeft() + theme.dp(24), row.getPaddingTop(),
                    row.getPaddingRight(), row.getPaddingBottom());
        }
        branch = null;
        return this;
    }

    /**
     * A row: "name .... value" or "name  value" puts the name on the left and the
     * value on the right; a #rrggbb is shown in its own colour, as nvim does.
     */
    private View row(String text, Runnable click) {
        String[] part = text.split("\\s*\\.{2,}\\s*|\\s{2,}", 2);
        View row;
        if (part.length == 2 && !part[0].trim().isEmpty() && !part[1].trim().isEmpty()) {
            LinearLayout pair = new LinearLayout(context);
            pair.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = label(part[0].trim(), theme.fg);
            name.setPadding(0, 0, 0, 0);
            TextView value = label("", theme.fg);
            value.setText(colours(part[1].trim()));
            value.setPadding(0, 0, 0, 0);
            pair.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            pair.addView(value);
            pair.setPadding(theme.dp(12), theme.dp(4), theme.dp(12), theme.dp(4));
            pair.setMinimumHeight(theme.dp(46));
            row = pair;
        } else {
            TextView one = label("", theme.fg);
            one.setText(colours(text));
            row = one;
        }
        row.setBackground(theme.pressable());
        row.setOnClickListener(v -> click.run());
        return row;
    }

    /** Hex colours in a text, drawn on themselves. */
    static CharSequence colours(String text) {
        android.text.SpannableString s = new android.text.SpannableString(text);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("#[0-9a-fA-F]{6}").matcher(text);
        while (m.find()) {
            int c = 0xff000000 | Integer.parseInt(text.substring(m.start() + 1, m.end()), 16);
            s.setSpan(new android.text.style.BackgroundColorSpan(c), m.start(), m.end(), 0);
            s.setSpan(new android.text.style.ForegroundColorSpan(Palette.light(c) ? 0xff000000 : 0xffffffff),
                    m.start(), m.end(), 0);
        }
        return s;
    }

    /** An item whose text is the user's own: shown as typed. */
    Tui exact(String text, Runnable command) {
        View row = row(text, () -> swap(command));
        if (branch != null) branch.add(row);
        rows.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return this;
    }

    /** A slider from 0 to 100 with its value beside it; "set" hears the value when let go. */
    Tui slider(String name, int start, Number set) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 0, theme.dp(12), 0);
        TextView label = label(name, theme.fg);
        row.addView(label, new LinearLayout.LayoutParams(-2, -2));
        int[] ends = theme.barColours();
        SeekBar bar = new SeekBar(context, ends[0], ends[1]);
        bar.setContentDescription(name);
        TextView value = label(start + "%", theme.fg);
        value.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        value.setMinWidth(theme.dp(64));
        bar.show(start / 100f);
        bar.live = true;
        int[] last = {start};
        bar.listener = f -> {
            int now = Math.round(f * 100);
            value.setText(now + "%");
            last[0] = now;
        };
        // the value goes out once the finger lifts, not at every step
        bar.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP) v.post(() -> set.chosen(last[0]));
            return false;
        });
        row.addView(bar, new LinearLayout.LayoutParams(0, theme.dp(40), 1));
        row.addView(value);
        if (branch != null) branch.add(row);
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
        theme.cursor(field);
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
        View row = row(Palette.title(text), command);
        if (branch != null) branch.add(row);
        rows.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return this;
    }

    /** The settings windows' one height: the rows fill it and scroll, whatever their number. */
    Tui tall() {
        tall = true;
        LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) scroll.getLayoutParams();
        p.height = 0;
        p.weight = 1;
        scroll.setLayoutParams(p);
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
        nextButton.setAlpha(nextCommand == null ? 0.35f : 1f);
        // Android's Back goes one level up, as "<" does, instead of closing all
        dialog.setOnKeyListener((d, key, event) -> {
            if (key != android.view.KeyEvent.KEYCODE_BACK) return false;
            if (event.getAction() == android.view.KeyEvent.ACTION_UP && !event.isCanceled()) goBack();
            return true;
        });
        if (!theme.animations || swapping) dialog.getWindow().setWindowAnimations(0);
        if (typing) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        } else if (tall) {
            // the keyboard takes room from the window rather than pushing it off the top
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        dialog.show();
        Window w = dialog.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(0));
        WindowManager.LayoutParams p = w.getAttributes();
        // as wide as the spaces: the same side gaps
        p.width = Math.max(theme.dp(240),
                context.getResources().getDisplayMetrics().widthPixels - 2 * theme.gap("gapSides"));
        if (bottom) {
            p.gravity = Gravity.BOTTOM;
            p.y = theme.dp(24);
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        w.setAttributes(p);
        return dialog;
    }

    /** ├ or └, drawn to the full height of its row so the lines join up. */
    View branchLine(boolean last) {
        Paint ink = new Paint();
        ink.setColor(theme.dim);
        ink.setStrokeWidth(theme.dp(1));
        View v = new View(context) {
            // as tall as the row once the row knows its height, never taller
            @Override protected void onMeasure(int w, int h) {
                setMeasuredDimension(theme.dp(30), MeasureSpec.getMode(h) == MeasureSpec.EXACTLY
                        ? MeasureSpec.getSize(h) : 0);
            }
            @Override protected void onDraw(Canvas c) {
                float x = theme.dp(14), mid = getHeight() / 2f;
                c.drawLine(x, 0, x, last ? mid : getHeight(), ink);
                c.drawLine(x, mid, getWidth(), mid, ink);
            }
        };
        v.setLayoutParams(new LinearLayout.LayoutParams(theme.dp(30), -1));
        return v;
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
