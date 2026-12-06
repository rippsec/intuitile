package dev.intuitile.launcher;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** The settings windows. Every change is saved at once and the home screen rebuilt. */
final class SettingsMenu {
    static final int PICK_WALLPAPER = 2, EXPORT = 3, IMPORT = 4;
    static final String[] MEDIA_ICONS = {"symbols", "ascii", "boxed"};

    private final Main activity;

    SettingsMenu(Main activity) {
        this.activity = activity;
    }

    /** Set when settings are opened from outside: the first window gets the keyboard. */
    private boolean typeFirst;

    /** Settings opened by the user: the keyboard is up in the first window, if so chosen. */
    SettingsMenu typing() {
        typeFirst = activity.theme.prefs.getBoolean("menuKeyboard", true);
        return this;
    }

    /** Sections that open one at a time, seven rows on screen. */
    /** The window to reopen if this one rebuilds the screen on closing: search, or ">"'s next. */
    private String jump;

    /** What ">" steps through, in order, round and round: window name and title. */
    private static final String[][] STEPS = {
            {"main", "Settings"}, {"look", "Look"}, {"themes", "Theme"}, {"colors", "Colors"},
            {"wallpaper", "Wallpaper"}, {"font", "Font"}, {"backing", "Text style"},
            {"lines", "Lines & frames"}, {"layout", "Layout"}, {"bar", "Bar modules"}, {"gaps", "Gaps"},
            {"spaces", "Spaces"}, {"icons", "App icons"}, {"marks", "Notification marks"},
            {"web", "Search with"},
    };
    /** The last of those shown; a window in between continues from it. */
    private static int step = -1;

    /** A settings window: "search..." at the top, ">" to the next settings window. */
    private Tui window(String title) {
        jump = null;
        for (int i = 0; i < STEPS.length; i++) if (STEPS[i][1].equals(title)) step = i;
        String next = STEPS[(step + 1) % STEPS.length][0];
        boolean type = typeFirst;
        typeFirst = false;
        Tui made = new Tui(activity, activity.theme, title).tall().search((text, into, close) -> {
            List<Entry> all = entries();
            List<String> words = new ArrayList<>();
            for (Entry e : all) words.add(e.words);
            for (int i : Find.matches(words, text)) {
                Entry e = all.get(i);
                TextView row = resultRow(e);
                row.setOnClickListener(v -> {
                    jump = "search";
                    close.run();
                    e.go.run();
                });
                into.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            if (into.getChildCount() == 0) {
                TextView none = resultRow("nothing found");
                none.setTextColor(activity.theme.dim);
                into.addView(none, new LinearLayout.LayoutParams(-1, activity.theme.dp(46)));
            }
        }).next(() -> {
            jump = next;
            show(next);
        });
        return type ? made.typing() : made;
    }

    private void up() {
        open(activity.viaLook ? look() : activity.viaHomeMenu ? home() : main());
    }

    Dialog main() {
        activity.viaHomeMenu = false;
        activity.viaLook = false;
        Theme t = activity.theme;
        Tui w = window("Settings").limit(7);
        String open = t.prefs.getString("section", "");

        if (section(w, open, "look")) {
            w.item("theme .......... " + shown(t.name()), () -> open(themes()));
            w.item("colors ........ >", () -> open(colours()));
            w.item("wallpaper ...... >", () -> open(wallpaper()));
            w.item("font ........... " + Palette.title(t.prefs.getString("font", Theme.FONTS[0])),
                    () -> open(choose("font", "Font", Theme.FONTS)));
            w.item("text style ..... " + Palette.title(t.prefs.getString("backing", Theme.BACKINGS[0])),
                    () -> open(textStyle()));
            w.item("lines & frames .. >", () -> open(lines()));
            w.item("animations ..... " + (t.animations ? "On" : "Off"), () -> {
                t.prefs.edit().putBoolean("animations", !t.animations).apply();
                apply("main");
            });
        }
        if (section(w, open, "layout")) {
            w.item("spaces & widgets >", () -> open(spaces()));
            w.item("bar, tiles, gaps >", () -> open(layoutLook()));
        }
        if (section(w, open, "status bar & lock")) {
            boolean full = t.prefs.getBoolean("fullscreen", false);
            w.item("fullscreen ..... " + (full ? "On" : "Off"), () -> {
                t.prefs.edit().putBoolean("fullscreen", !full).apply();
                apply("main");
            });
            if (!full) {
                boolean line = t.prefs.getBoolean("statusLine", false);
                w.item("status line .... " + (line ? "Below" : "Off"), () -> {
                    t.prefs.edit().putBoolean("statusLine", !line).apply();
                    apply("main");
                });
            }
            boolean tap = t.prefs.getBoolean("doubleTap", true);
            w.item("double tap lock  " + (tap ? "On" : "Off"), () -> {
                t.prefs.edit().putBoolean("doubleTap", !tap).apply();
                apply("main");
            });
        }
        if (section(w, open, "apps")) {
            boolean swipe = t.prefs.getBoolean("swipeApps", false);
            w.item("swipe up apps .. " + (swipe ? "On" : "Off"), () -> {
                t.prefs.edit().putBoolean("swipeApps", !swipe).apply();
                apply("main");
            });
            boolean keyboard = t.prefs.getBoolean("drawerKeyboard", true);
            w.item("auto keyboard .. " + (keyboard ? "On" : "Off"), () -> {
                t.prefs.edit().putBoolean("drawerKeyboard", !keyboard).apply();
                apply("main");
            });
            String appIcons = t.prefs.getString("icons", AppIcons.STYLES[0]);
            w.item("app icons ...... " + Palette.title(appIcons), () -> open(appIcons()));
            String marks = t.prefs.getString("marks", Marks.STYLES[0]);
            w.item("notif marks .... " + Palette.title(marks), () -> open(marks()));
            if (!MediaBar.allowed(activity)) {
                w.item("grant notification access >", () -> activity.startActivity(
                        new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
            }
        }
        if (section(w, open, "search")) {
            w.item("search with .... >", () -> open(webSearch()));
        }
        if (section(w, open, "backup")) {
            w.item("export settings >", () -> file(Intent.ACTION_CREATE_DOCUMENT, EXPORT));
            w.item("import settings >", () -> file(Intent.ACTION_OPEN_DOCUMENT, IMPORT));
        }
        // to the long press menu on blank spaces; elsewhere there is nothing before
        w.item("[ back ]", () -> {
            if (activity.onBlankSpace()) open(home());
        });
        return w.show();
    }

    private void file(String action, int request) {
        Intent i = new Intent(action).addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(request == EXPORT ? "text/plain" : "*/*");
        if (request == EXPORT) i.putExtra(Intent.EXTRA_TITLE, "intuitile-backup.txt");
        try {
            activity.startActivityForResult(i, request);
        } catch (ActivityNotFoundException e) {
            toast("No file window on this phone");
        }
    }

    /** Shows what a file would change before anything is touched. */
    void confirmImport(Backup backup) {
        if (backup == null) {
            toast("That is not a launcher backup file");
            return;
        }
        int settings = 0, renames = 0;
        boolean picture = false, layout = false;
        for (Backup.Entry e : backup.entries) {
            if (e.file.equals("names")) renames++;
            else if (e.file.equals("wallpaper")) picture = true;
            else settings++;
            layout |= e.key.equals("layout");
        }
        Tui w = window("Import settings?");
        w.note("This replaces your current settings:\n" + settings + " settings, " + renames
                + " renamed apps,\n" + (layout ? "a layout of spaces" : "no layout") + ", "
                + (picture ? "a wallpaper" : "no wallpaper")
                + (backup.rejected > 0 ? "\n" + backup.rejected + " lines were refused" : ""));
        w.item("yes, replace them", () -> {
            try {
                Transfer.apply(activity, backup);
                apply("main");
            } catch (java.io.IOException | IllegalArgumentException e) {
                toast("Import failed: " + e.getMessage());
            }
        });
        w.item("< back", () -> open(main()));
        open(w.show());
    }

    /** A setting that can be found by name: where it lives and what choosing it does. */
    /** A setting the search finds: where it is, its name, other words for it, and the way there. */
    private static final class Entry {
        final String where, name, words;
        final Runnable go;
        Entry(String where, String name, String words, Runnable go) {
            this.where = where;
            this.name = name;
            this.words = name + " " + where.replace(" > ", " ") + " " + words;
            this.go = go;
        }
    }

    private List<Entry> entries() {
        List<Entry> e = new ArrayList<>();
        String look = "Look", lines = "Look > Lines & frames", layout = "Layout", bar = "Layout > Bar modules",
                status = "Status bar & lock", apps = "Apps", spaces = "Spaces", widgets = "Spaces > Widget settings",
                wall = "Look > Wallpaper", colours = "Look > Colors";
        Runnable toLook = () -> open(look()), toLines = () -> open(lines()), toLayout = () -> open(layoutLook()),
                toBar = () -> open(barModules()), toStatus = () -> section("status bar & lock"),
                toApps = () -> section("apps"), toSpaces = () -> open(spaces()), toWall = () -> open(wallpaper()),
                toColours = () -> open(colours());
        e.add(new Entry(look, "theme", "color scheme dark light", () -> open(themes())));
        e.add(new Entry(look, "colors", "wheel hex custom colour", toColours));
        e.add(new Entry(look, "wallpaper", "picture background image", toWall));
        e.add(new Entry(look, "font", "text typeface", () -> open(choose("font", "Font", Theme.FONTS))));
        e.add(new Entry(look, "text size", "font size bigger smaller scale zoom larger", () -> open(textSize())));
        e.add(new Entry(look, "text style", "box fill frame shadow glow readability",
                () -> open(textStyle())));
        e.add(new Entry(look, "lines & frames", "border divider", toLines));
        e.add(new Entry(look, "animations", "motion swipe transition", toLook));
        e.add(new Entry(look, "settings keyboard", "menu search typing open", toLook));
        e.add(new Entry("Look > Text style", "opacity", "widget background transparency alpha see through fill", () -> open(textStyle())));
        e.add(new Entry("Look > Text style", "shadow & glow color", "text style", () -> open(textStyle())));
        e.add(new Entry(colours, "solid wallpaper color", "background plain", toColours));
        e.add(new Entry(colours, "save as theme", "own colors keep", toColours));
        e.add(new Entry(wall, "choose a picture", "image photo background", toWall));
        e.add(new Entry(wall, "solid color", "plain background", toWall));
        e.add(new Entry(wall, "colors from the picture", "pywal palette", toWall));
        e.add(new Entry(wall, "darken the picture", "shade dim", toWall));
        e.add(new Entry(lines, "frames around widgets", "border box lists drawer search pinned", toLines));
        e.add(new Entry(lines, "frame around status bar", "border box polybar bar", toLines));
        e.add(new Entry(lines, "lines between pinned apps", "divider", toLines));
        e.add(new Entry(lines, "lines in the app list", "divider drawer", toLines));
        e.add(new Entry(lines, "line color", "border colour", toLines));
        e.add(new Entry(lines, "line width", "thickness border stroke", toLines));
        e.add(new Entry(layout, "bar on top", "polybar status bar static", toLayout));
        e.add(new Entry(layout, "tiled app, work & search pages", "lists drawer window full", toLayout));
        e.add(new Entry(layout, "page dots", "indicator", toLayout));
        e.add(new Entry(layout, "endless swiping", "loop infinite scroll wrap around circle", toLayout));
        e.add(new Entry(layout, "gaps", "padding margin space between top bottom sides", () -> open(gaps())));
        e.add(new Entry(layout, "bar modules", "polybar status order hide show", toBar));
        e.add(new Entry(bar, "volume & brightness sliding", "sideways up down level", toBar));
        e.add(new Entry(bar, "weather", "temperature icon", toBar));
        e.add(new Entry(bar, "degrees", "celsius fahrenheit", toBar));
        e.add(new Entry(bar, "battery percent", "charge", toBar));
        e.add(new Entry(bar, "weather place", "city location", toBar));
        e.add(new Entry(spaces, "spaces & widgets", "home screen workspace page add remove order rename fold", toSpaces));
        e.add(new Entry(spaces, "new space", "add apps work search page blank", () -> open(newSpace())));
        e.add(new Entry(spaces, "add widgets", "sketch notices sliders buttons clock media terminal termux", toSpaces));
        e.add(new Entry(spaces, "apps tiled, work tiled", "app list widget drawer inside space", toSpaces));
        e.add(new Entry(widgets, "clock", "seconds next alarm time date", () -> open(widgetSettings("clock"))));
        e.add(new Entry(widgets, "world clock", "time zone city cities", () -> open(widgetSettings("world clock"))));
        e.add(new Entry(widgets, "media", "audio icons music buttons", () -> open(widgetSettings("media"))));
        e.add(new Entry(widgets, "pinned apps", "rows lines scrollbar", () -> open(widgetSettings("pinned"))));
        e.add(new Entry(widgets, "notifications", "notices all list", () -> open(widgetSettings("notices"))));
        e.add(new Entry(status, "fullscreen", "home screen android status bar hide", toStatus));
        e.add(new Entry(status, "status line", "home screen bar tray below", toStatus));
        e.add(new Entry(status, "double tap lock", "home screen turn off screen", toStatus));
        e.add(new Entry(apps, "swipe up for apps", "drawer gesture open list", toApps));
        e.add(new Entry(apps, "auto keyboard", "drawer search typing", toApps));
        e.add(new Entry(apps, "app icons", "original mono symbols", () -> open(appIcons())));
        e.add(new Entry(apps, "notification marks", "badge counter asterisk", () -> open(marks())));
        e.add(new Entry("Search", "search with", "web engine google duckduckgo assistant ai", () -> open(webSearch())));
        e.add(new Entry("Backup", "export settings", "save file", () -> file(Intent.ACTION_CREATE_DOCUMENT, EXPORT)));
        e.add(new Entry("Backup", "import settings", "restore file", () -> file(Intent.ACTION_OPEN_DOCUMENT, IMPORT)));
        return e;
    }

    /** Shows the main window with one section open, for settings that are switched there. */
    private void section(String name) {
        activity.theme.prefs.edit().putString("section", name).apply();
        open(main());
    }

    private Dialog search() {
        return search("");
    }

    /** A search result: where the setting is, dim, and the setting itself below it, set in. */
    private TextView resultRow(Entry e) {
        TextView row = resultRow(e.name);
        String where = e.where.replace(" > ", " \u203a ");
        android.text.SpannableString text = new android.text.SpannableString(
                where + "\n  \u2514 " + Palette.title(e.name));
        text.setSpan(new android.text.style.ForegroundColorSpan(activity.theme.dim), 0, where.length(), 0);
        text.setSpan(new android.text.style.RelativeSizeSpan(0.8f), 0, where.length(), 0);
        row.setText(text);
        row.setPadding(activity.theme.dp(12), activity.theme.dp(6), activity.theme.dp(12), activity.theme.dp(6));
        row.setMinHeight(activity.theme.dp(46));
        return row;
    }

    private TextView resultRow(String name) {
        TextView row = new TextView(activity);
        row.setText(Palette.title(name));
        row.setTypeface(activity.theme.mono);
        row.setTextSize(16);
        row.setTextColor(activity.theme.fg);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(activity.theme.dp(12), 0, activity.theme.dp(12), 0);
        row.setBackground(activity.theme.pressable());
        return row;
    }

    /** All settings by name; "start" is what was typed before the window opened. */
    private Dialog search(String start) {
        Tui w = new Tui(activity, activity.theme, "Search settings").tall();
        List<Entry> all = entries();
        List<String> words = new ArrayList<>();
        for (Entry e : all) words.add(e.words);
        EditText field = new EditText(activity);
        field.setTypeface(activity.theme.mono);
        field.setTextSize(16);
        field.setTextColor(activity.theme.fg);
        field.setHintTextColor(activity.theme.dim);
        field.setHint(activity.theme.searchHint("what to change"));
        field.setSingleLine(true);
        field.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        activity.theme.cursor(field);
        field.setText(start);
        field.setSelection(start.length());
        LinearLayout found = new LinearLayout(activity);
        found.setOrientation(LinearLayout.VERTICAL);
        Dialog[] shown = new Dialog[1];
        Runnable list = () -> {
            found.removeAllViews();
            for (int i : Find.matches(words, field.getText().toString())) {
                Entry e = all.get(i);
                TextView row = resultRow(e);
                row.setOnClickListener(v -> {
                    shown[0].dismiss();
                    e.go.run();
                });
                found.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            if (found.getChildCount() == 0) {
                TextView none = new TextView(activity);
                none.setText("  nothing found");
                none.setTypeface(activity.theme.mono);
                none.setTextColor(activity.theme.dim);
                found.addView(none);
            }
        };
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { list.run(); }
        });
        field.setOnEditorActionListener((v, action, event) -> {
            List<Integer> first = Find.matches(words, field.getText().toString());
            if (!first.isEmpty()) {
                shown[0].dismiss();
                all.get(first.get(0)).go.run();
            }
            return true;
        });
        list.run();
        w.view(field);
        w.view(found);
        w.item("< back", () -> open(main()));
        shown[0] = w.show();
        // the keyboard is up at once: searching is typing
        shown[0].getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        field.requestFocus();
        return shown[0];
    }

    /** Adds a section heading and says whether its rows should follow. */
    private boolean section(Tui w, String open, String name) {
        boolean is = open.equals(name);
        w.endBranch();
        w.item((is ? "\u25be " : "\u25b8 ") + Palette.title(name), () -> {
            activity.theme.prefs.edit().putString("section", is ? "" : name).apply();
            open(main());
        });
        if (is) {
            w.revealLast();
            w.branch();
        }
        return is;
    }

    /** What a long press on the home screen offers. */
    Dialog home() {
        String here = activity.currentSpace();
        activity.viaHomeMenu = true;
        activity.viaLook = false;
        Tui w = window(here);
        w.item("all settings >", () -> open(main()));
        w.item("widgets here >", () -> open(widgetsOf(here)));
        w.item("spaces >", () -> open(spaces()));
        w.item("layout: bar, tiles, gaps >", () -> open(layoutLook()));
        w.item("look: theme, wallpaper, font >", () -> open(look()));
        w.primary("remove this space", () -> open(confirmRemove(here)));
        w.item("[ back ]", () -> {});
        return w.show();
    }

    /** Colours, pictures and type, in one place. */
    private Dialog look() {
        Theme t = activity.theme;
        activity.viaLook = true;
        Tui w = window("Look");
        w.item("theme .......... " + shown(t.name()), () -> open(themes()));
        w.item("colors ........ >", () -> open(colours()));
        w.item("wallpaper ...... >", () -> open(wallpaper()));
        w.item("font ........... " + Palette.title(t.prefs.getString("font", Theme.FONTS[0])),
                () -> open(choose("font", "Font", Theme.FONTS)));
        w.item("text style ..... " + Palette.title(t.prefs.getString("backing", Theme.BACKINGS[0])),
                () -> open(textStyle()));
        w.item("lines & frames .. >", () -> open(lines()));
        w.item("text size ...... " + t.prefs.getInt("textScale", 100) + "%", () -> open(textSize()));
        w.item("settings keyboard .. " + (t.prefs.getBoolean("menuKeyboard", true) ? "On" : "Off"), () -> {
            t.prefs.edit().putBoolean("menuKeyboard", !t.prefs.getBoolean("menuKeyboard", true)).apply();
            open(look());
        });
        w.item("animations ..... " + (t.animations ? "On" : "Off"), () -> {
            t.prefs.edit().putBoolean("animations", !t.animations).apply();
            apply("look");
        });
        w.item("< back", () -> {
            activity.viaLook = false;
            open(activity.viaHomeMenu ? home() : main());
        });
        return w.show();
    }

    private Layout layout() {
        return Main.layout(activity.theme);
    }

    /** Saves the spaces, rebuilds, and reopens a window while showing "space". */
    private void save(Layout layout, String reopen, String space) {
        activity.theme.prefs.edit().putString("layout", layout.text()).apply();
        activity.rebuild(reopen, space);
    }

    private interface Go { void to(String window); }

    /** Every space and its widgets in one tree: tap to change, drag "=" to move. */
    private Dialog spaces() {
        Tui w = window("Spaces");
        LinearLayout tree = new LinearLayout(activity);
        tree.setOrientation(LinearLayout.VERTICAL);
        boolean[] changed = {false};
        String[] next = {null};
        Go go = where -> {
            next[0] = where;
            w.dialog.dismiss();
        };
        w.note("Tap a space to fold it, hold it to rename, set as home or delete. Drag \u2261 to move.");
        fillTree(w, tree, changed, go);
        w.view(tree);
        w.item("< back", () -> next[0] = activity.viaHomeMenu ? "home" : "main");
        Dialog d = w.show();
        d.setOnDismissListener(x -> {
            if (activity.isDestroyed()) return;
            activity.getWindow().getDecorView().post(() -> {
                if (changed[0]) {
                    activity.rebuild(jump != null ? jump : next[0], activity.currentSpace());
                } else if (next[0] != null) {
                    show(next[0]);
                }
            });
        });
        return d;
    }

    /** Spaces whose widgets show in the tree; the others are folded. */
    private static final java.util.Set<String> UNFOLDED = new java.util.HashSet<>();
    private static boolean unfoldedOnce;

    private void fillTree(Tui w, LinearLayout tree, boolean[] changed,
            Go go) {
        tree.removeAllViews();
        Layout l = layout();
        if (!unfoldedOnce) {
            // the first time, the space being looked at is open
            unfoldedOnce = true;
            UNFOLDED.add(activity.currentSpace());
        }
        for (Layout.Space s : l.spaces) {
            boolean blank = s.kind.equals(Layout.BLANK), open = blank && UNFOLDED.contains(s.name);
            LinearLayout head = new LinearLayout(activity);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setTag(new String[] {"space", s.name});
            head.setBackground(activity.theme.pressable());
            // a tap folds or unfolds; the space's own options are a hold away
            if (blank) {
                head.setContentDescription((open ? "Fold " : "Unfold ") + s.name);
                head.setOnClickListener(v -> {
                    if (open) UNFOLDED.remove(s.name);
                    else UNFOLDED.add(s.name);
                    fillTree(w, tree, changed, go);
                });
            }
            head.setOnLongClickListener(v -> {
                go.to("space:" + s.name);
                return true;
            });
            TextView fold = w.label(blank ? (open ? "\u25be" : "\u25b8") : " ", activity.theme.fg);
            fold.setPadding(activity.theme.dp(4), 0, activity.theme.dp(4), 0);
            head.addView(fold, new LinearLayout.LayoutParams(activity.theme.dp(34), -2));
            TextView name = w.label(s.name + (s.name.equals(l.home()) ? "  [home]" : "")
                    + (blank && !open && !s.widgets.isEmpty() ? "  (" + s.widgets.size() + ")" : ""),
                    activity.theme.fg);
            name.setTypeface(activity.theme.mono, android.graphics.Typeface.BOLD);
            name.setSingleLine(true);
            head.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            // drag the grip to move the whole space, its widgets with it
            head.addView(spaceGrip(w, tree, head, s.name, () -> {
                if (readSpaces(tree)) changed[0] = true;
                fillTree(w, tree, changed, go);
            }));
            tree.addView(head);
            if (!open) continue;
            for (String widget : s.widgets) {
                LinearLayout row = new LinearLayout(activity);
                row.setPadding(activity.theme.dp(34), 0, 0, 0); // under the fold arrow
                row.addView(w.branchLine(false));
                TextView item = w.label(activity.widgets().label(widget), activity.theme.fg);
                item.setSingleLine(true);
                item.setBackground(activity.theme.pressable());
                item.setOnClickListener(v -> go.to("item:" + widget));
                row.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
                row.addView(w.handle(tree, row, widget, () -> {
                    if (readTree(tree)) changed[0] = true;
                    fillTree(w, tree, changed, go);
                }));
                row.setTag(new String[] {"widget", widget});
                tree.addView(row);
            }
            LinearLayout add = new LinearLayout(activity);
            add.setPadding(activity.theme.dp(34), 0, 0, 0);
            add.addView(w.branchLine(true));
            add.addView(w.label("[+] add", activity.theme.dim), new LinearLayout.LayoutParams(0, -2, 1));
            add.setBackground(activity.theme.pressable());
            add.setTag(new String[] {"add", s.name});
            add.setOnClickListener(v -> go.to("add:" + s.name));
            tree.addView(add);
        }
        // a new space joins the tree at its end
        TextView more = w.label("[+] new space", activity.theme.dim);
        more.setPadding(activity.theme.dp(46), more.getPaddingTop(), more.getPaddingRight(), more.getPaddingBottom());
        more.setBackground(activity.theme.pressable());
        more.setTag(new String[] {"end", ""});
        more.setOnClickListener(v -> go.to("newspace"));
        tree.addView(more);
    }

    /** A space's rows in the tree: its heading and, when open, its widgets and "add". */
    private static List<View> group(LinearLayout tree, View head) {
        List<View> rows = new ArrayList<>();
        for (int i = tree.indexOfChild(head); i < tree.getChildCount(); i++) {
            View row = tree.getChildAt(i);
            String kind = ((String[]) row.getTag())[0];
            if (!rows.isEmpty() && (kind.equals("space") || kind.equals("end"))) break;
            rows.add(row);
        }
        return rows;
    }

    private static int height(List<View> rows) {
        int h = 0;
        for (View v : rows) h += v.getHeight();
        return Math.max(1, h);
    }

    /** "≡" on the left of a space: drag up or down past a neighbouring space to swap them. */
    private View spaceGrip(Tui w, LinearLayout tree, View head, String name, Runnable dropped) {
        TextView grip = w.label("\u2261", activity.theme.dim);
        grip.setContentDescription("Drag " + name);
        float[] from = {0};
        grip.setOnTouchListener((v, e) -> {
            int action = e.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN) {
                from[0] = e.getRawY();
                grip.getParent().requestDisallowInterceptTouchEvent(true);
                head.setBackgroundColor(activity.theme.press);
            } else if (action == android.view.MotionEvent.ACTION_MOVE) {
                List<View> mine = group(tree, head);
                int start = tree.indexOfChild(head), end = start + mine.size();
                float dy = e.getRawY() - from[0];
                if (dy > 0 && end < tree.getChildCount()
                        && ((String[]) tree.getChildAt(end).getTag())[0].equals("space")) {
                    List<View> next = group(tree, tree.getChildAt(end));
                    int h = height(next);
                    if (dy > h * 0.6f) {
                        for (int i = 0; i < next.size(); i++) {
                            tree.removeView(next.get(i));
                            tree.addView(next.get(i), start + i);
                        }
                        from[0] += h;
                    }
                } else if (dy < 0 && start > 0) {
                    int at = start - 1;
                    while (at > 0 && !((String[]) tree.getChildAt(at).getTag())[0].equals("space")) at--;
                    List<View> before = group(tree, tree.getChildAt(at));
                    int h = height(before);
                    if (-dy > h * 0.6f) {
                        for (int i = 0; i < mine.size(); i++) {
                            tree.removeView(mine.get(i));
                            tree.addView(mine.get(i), at + i);
                        }
                        from[0] -= h;
                    }
                }
            } else if (action == android.view.MotionEvent.ACTION_UP
                    || action == android.view.MotionEvent.ACTION_CANCEL) {
                head.setBackground(null);
                tree.post(dropped);
            }
            return true;
        });
        return grip;
    }

    /** The order of the spaces from their headings; false if unchanged. */
    private boolean readSpaces(LinearLayout tree) {
        Layout l = layout();
        List<String> order = new ArrayList<>();
        for (int i = 0; i < tree.getChildCount(); i++) {
            String[] tag = (String[]) tree.getChildAt(i).getTag();
            if (tag[0].equals("space")) order.add(tag[1]);
        }
        String before = l.text();
        java.util.Collections.sort(l.spaces, (a, b) -> order.indexOf(a.name) - order.indexOf(b.name));
        if (l.text().equals(before)) return false;
        activity.theme.prefs.edit().putString("layout", l.text()).apply();
        return true;
    }

    /** Takes the order from the rows; refused if a widget was dropped outside a blank space. */
    private boolean readTree(LinearLayout tree) {
        Layout l = layout();
        java.util.Map<String, List<String>> held = new java.util.HashMap<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        Layout.Space under = null;
        for (int i = 0; i < tree.getChildCount(); i++) {
            String[] tag = (String[]) tree.getChildAt(i).getTag();
            if (tag[0].equals("space")) {
                under = l.find(tag[1]);
            } else if (tag[0].equals("widget")) {
                if (under == null || !under.kind.equals(Layout.BLANK)) {
                    toast("Widgets live in blank spaces");
                    return false;
                }
                if (!held.containsKey(under.name)) held.put(under.name, new ArrayList<>());
                held.get(under.name).add(tag[1]);
                seen.add(tag[1]);
            }
        }
        String before = l.text();
        for (Layout.Space s : l.spaces) {
            // a folded space shows no rows: it keeps its widgets, and takes any dropped on it
            List<String> kept = new ArrayList<>();
            if (!UNFOLDED.contains(s.name)) for (String w : s.widgets) if (!seen.contains(w)) kept.add(w);
            s.widgets.clear();
            s.widgets.addAll(kept);
            if (held.containsKey(s.name)) s.widgets.addAll(held.get(s.name));
        }
        if (l.text().equals(before)) return false;
        activity.theme.prefs.edit().putString("layout", l.text()).apply();
        return true;
    }

    /** One widget, chosen in the tree. */
    private Dialog widgetItem(String widget) {
        Layout.Space s = layout().where(widget);
        if (s == null) return spaces();
        boolean[] changed = {false};
        Tui w = window(activity.widgets().label(widget));
        if (hasSettings(widget)) w.item("settings >", () -> open(widgetSettings(widget)));
        if (widget.startsWith("android:")) {
            int id = Integer.parseInt(widget.substring(8));
            for (int by : new int[] {40, -40}) {
                w.again(by > 0 ? "[+] taller" : "[-] shorter", () -> {
                    activity.widgets().resize(id, by);
                    changed[0] = true;
                });
            }
        }
        w.item("[x] remove", () -> {
            Layout l = layout();
            l.take(widget);
            save(l, "widgets:" + s.name, activity.currentSpace());
        });
        String back = "widgets:" + s.name;
        w.item("< back", () -> {
            if (changed[0]) activity.rebuild(back, activity.currentSpace());
            else show(back);
        });
        return w.show();
    }

    private Dialog arrangeSpaces() {
        boolean[] changed = {false};
        Tui w = window("Order of spaces").limit(8);
        w.note("Top is the leftmost.");
        w.arrange(new Tui.Order() {
            @Override public List<String> keys() {
                List<String> names = new ArrayList<>();
                for (Layout.Space s : layout().spaces) names.add(s.name);
                return names;
            }
            @Override public String name(String key) { return key; }
            @Override public void move(String key, int by) {
                Layout l = layout();
                l.move(key, by);
                activity.theme.prefs.edit().putString("layout", l.text()).apply();
                changed[0] = true;
            }
        });
        return lasting(w, changed, "spaces", activity.currentSpace());
    }

    private Dialog newSpace() {
        Layout l = layout();
        Tui w = window("New space");
        w.item("[+] blank, for widgets", () -> {
            Layout.Space made = l.add(Layout.BLANK);
            save(l, "widgets:" + made.name, made.name);
        });
        for (String kind : new String[] {Layout.SEARCH, Layout.APPS, Layout.WORK}) {
            if (!l.has(kind)) {
                String what = kind.equals(Layout.SEARCH) ? "web search page"
                        : kind.equals(Layout.APPS) ? "app list page" : "work app list page";
                w.item("[+] " + what, () -> {
                    Layout.Space made = l.add(kind);
                    save(l, "spaces", made.name);
                });
            }
        }
        w.item("< back", () -> open(spaces()));
        return w.show();
    }

    private Dialog space(String name) {
        Layout l = layout();
        Layout.Space s = l.find(name);
        if (s == null) return spaces();
        Tui w = window(name);
        w.item("rename >", () -> open(rename(name)));
        if (!name.equals(l.home())) {
            w.item("[*] set as home", () -> {
                l.setHome(name);
                save(l, "spaces", name);
            });
        }
        w.item("[x] delete", () -> open(confirmRemove(name)));
        w.item("< back", () -> open(spaces()));
        return w.show();
    }

    private Dialog confirmRemove(String name) {
        Tui w = window("Remove " + name + "?");
        w.note("Its widgets can be added again elsewhere.");
        w.item("yes, remove it", () -> {
            Layout l = layout();
            if (l.remove(name)) save(l, null, l.home());
            else toast("Keep at least one blank space");
        });
        w.item("no", () -> {});
        return w.show();
    }

    private Dialog rename(String old) {
        Tui w = window("Rename " + old);
        w.input(old, "name", name -> {
            Layout l = layout();
            String refusal = l.refusal(old, name);
            if (refusal != null) {
                toast(refusal);
                open(rename(old));
                return;
            }
            l.rename(old, name);
            save(l, "space:" + name, name);
        });
        w.item("< back", () -> open(space(old)));
        return w.show();
    }

    /** Ticking a widget that sits in another space moves it here. */
    private Dialog widgetsOf(String name) {
        Layout.Space s = layout().find(name);
        if (s == null || !s.kind.equals(Layout.BLANK)) return spaces();
        boolean[] changed = {false};
        String[] next = {null};
        Tui w = window(name + ": widgets here");
        if (s.widgets.isEmpty()) w.note("Nothing here yet.");
        else w.note("Top to bottom. Tap one for its settings, drag \u2261 to move.");
        w.arrange(new Tui.Order() {
            @Override public List<String> keys() { return new ArrayList<>(layout().find(name).widgets); }
            @Override public String name(String key) { return activity.widgets().label(key); }
            @Override public void move(String key, int by) {
                Layout l = layout();
                l.shift(key, by);
                activity.theme.prefs.edit().putString("layout", l.text()).apply();
                changed[0] = true;
            }
            @Override public void tap(String key) {
                next[0] = "item:" + key;
                w.dialog.dismiss();
            }
            @Override public boolean removable() { return true; }
            @Override public void remove(String key) {
                Layout l = layout();
                l.take(key);
                activity.theme.prefs.edit().putString("layout", l.text()).apply();
                changed[0] = true;
            }
        });
        w.primary("[+] add widgets", () -> next[0] = "add:" + name);
        w.item("< back", () -> next[0] = activity.viaHomeMenu && name.equals(activity.currentSpace())
                ? "home" : "spaces");
        Dialog d = w.show();
        d.setOnDismissListener(x -> {
            if (activity.isDestroyed()) return;
            activity.getWindow().getDecorView().post(() -> {
                if (changed[0]) activity.rebuild(next[0], name);
                else if (next[0] != null) show(next[0]);
            });
        });
        return d;
    }

    /** Everything that can be placed here; ticking one that sits elsewhere moves it. */
    private Dialog addWidgets(String name) {
        Layout l = layout();
        Layout.Space s = l.find(name);
        if (s == null || !s.kind.equals(Layout.BLANK)) return spaces();
        Tui w = window(name + ": add widgets");
        for (String widget : Layout.WIDGETS) {
            Layout.Space where = l.where(widget);
            boolean here = where == s;
            String elsewhere = where == null || here ? "" : "  (" + where.name + ")";
            w.exact((here ? "[x] " : "[ ] ") + widget + elsewhere, () -> {
                if (here) l.take(widget);
                else l.put(widget, name);
                save(l, "add:" + name, name);
            });
        }
        w.item("[+] android widget >", () -> activity.widgets().choose(name));
        w.item("[+] gap", () -> {
            Layout now = layout();
            now.put(now.newGap(), name);
            save(now, "add:" + name, name);
        });
        w.item("[+] filled gap", () -> {
            Layout now = layout();
            now.put(now.newFill(), name);
            save(now, "add:" + name, name);
        });
        w.item("[+] terminal", () -> {
            Layout now = layout();
            now.put(now.newTerminal(), name);
            save(now, "add:" + name, name);
        });
        w.item("< back", () -> open(widgetsOf(name)));
        return w.show();
    }

    /**
     * Shows a window whose changes are saved as they happen. The screen is rebuilt
     * once, when it closes; "< back" then returns to the window named "back".
     */
    private Dialog lasting(Tui w, boolean[] changed, String back, String space) {
        boolean[] done = {false};
        w.item("< back", () -> done[0] = true);
        Dialog d = w.show();
        d.setOnDismissListener(x -> {
            if (activity.isDestroyed()) return;
            // after the row's own command, which runs right after dismissing
            activity.getWindow().getDecorView().post(() -> {
                if (changed[0]) {
                    activity.rebuild(jump != null ? jump : done[0] ? back : null, space);
                }
                else if (done[0] && back != null) show(back);
            });
        });
        return d;
    }

    private Dialog lines() {
        Tui w = window("Lines & frames");
        toggle(w, "widgetFrames", "frames around widgets", false, "lines");
        toggle(w, "barFrame", "frame around status bar", true, "lines");
        toggle(w, "pinnedLines", "lines between pinned apps", true, "lines");
        toggle(w, "listLines", "lines in the app list", false, "lines");
        w.item("color ......... " + Palette.hex(activity.theme.frame), () -> open(lineColour()));
        boolean[] changed = {false};
        w.stepper("width (px)", activity.theme.prefs.getInt("lineWidth", 1), 1, 1, 16, value -> {
            activity.theme.prefs.edit().putInt("lineWidth", value).apply();
            activity.theme.restyled();
        });
        // the screen follows each tap
        return lasting(w, changed, activity.viaLook ? "look" : activity.viaHomeMenu ? "home" : "main",
                activity.currentSpace());
    }

    /** The look of the screens themselves: the static bar, tiled pages and gaps. */
    private Dialog layoutLook() {
        Theme t = activity.theme;
        Tui w = window("Layout");
        toggle(w, "barLine", "bar on top", true, "layout");
        w.item("bar modules >", () -> open(barModules()));
        boolean tiled = t.prefs.getString("drawer", "full").equals("tiled");
        w.item((tiled ? "[x] " : "[ ] ") + "tiled app, work & search pages", () -> {
            t.prefs.edit().putString("drawer", tiled ? "full" : "tiled").apply();
            apply("layout");
        });
        toggle(w, "dots", "page dots", true, "layout");
        toggle(w, "loopSpaces", "endless swiping", false, "layout");
        w.item("gaps >", () -> open(gaps()));
        w.note("App lists inside a space: add \"apps tiled\" or \"work tiled\" under Widgets.");
        w.item("< back", () -> open(activity.viaHomeMenu ? home() : main()));
        return w.show();
    }

    private Dialog gaps() {
        boolean[] changed = {false};
        SharedPreferences p = activity.theme.prefs;
        Tui w = window("Gaps");
        boolean uniform = p.getString("gapMode", "free").equals("uniform");
        w.item("edges .......... " + (uniform ? "Uniform" : "Free"), () -> {
            changed[0] = false; // rebuilt right here
            SharedPreferences.Editor edit = p.edit().putString("gapMode", uniform ? "free" : "uniform");
            if (!uniform) {
                int all = p.getInt("gapTop", 12);
                edit.putInt("gapBottom", all).putInt("gapSides", all);
            }
            edit.apply();
            apply("gaps");
        });
        if (uniform) {
            w.stepper("all edges", p.getInt("gapTop", 12), 4, 0, 96, value -> {
                p.edit().putInt("gapTop", value).putInt("gapBottom", value).putInt("gapSides", value).apply();
                activity.applyGaps();
            });
        } else {
            String[][] edges = {{"gapTop", "top"}, {"gapBottom", "bottom"}, {"gapSides", "sides"}};
            for (String[] gap : edges) {
                w.stepper(gap[1], p.getInt(gap[0], gap[0].equals("gapSides") ? 32 : 12), 4, 0, 96, value -> {
                    p.edit().putInt(gap[0], value).apply();
                    activity.applyGaps();
                });
            }
        }
        w.note("Between widgets, on its own:");
        w.stepper("between", p.getInt("gapBetween", 12), 4, 0, 96, value -> {
            p.edit().putInt("gapBetween", value).apply();
            activity.applyGaps();
        });
        return lasting(w, changed, "layout", activity.currentSpace());
    }

    private Dialog webSearch() {
        Tui w = window("Search with").limit(8);
        String current = activity.theme.prefs.getString("engine", Web.ENGINES[0]);
        for (Map.Entry<String, String> target : Targets.all(activity).entrySet()) {
            w.exact((target.getKey().equals(current) ? "(*) " : "( ) ") + target.getValue(), () -> {
                activity.theme.prefs.edit().putString("engine", target.getKey()).apply();
                apply("web");
            });
        }
        w.item("< back", this::up);
        return w.show();
    }

    private void toggle(Tui w, String key, String name, boolean unset, String reopen) {
        boolean on = activity.theme.prefs.getBoolean(key, unset);
        w.item((on ? "[x] " : "[ ] ") + name, () -> {
            activity.theme.prefs.edit().putBoolean(key, !on).apply();
            apply(reopen);
        });
    }

    /** Whether the hold panel of this widget offers settings of its own. */
    static boolean hasSettings(String name) {
        return name.equals("clock") || name.equals("media") || name.equals("notices")
                || name.equals("pinned") || name.equals("world clock") || name.equals("termux")
                || TerminalWidget.is(name);
    }

    /** The settings that belong to one widget, reached by holding it. */
    private Dialog widgetSettings(String name) {
        String here = "widget:" + name;
        if (TerminalWidget.is(name)) return terminalSettings(name);
        Tui w = window(Palette.title(name));
        switch (name) {
            case "clock":
                toggle(w, "clock", "time", true, here);
                toggle(w, "clockSeconds", "seconds", false, here);
                toggle(w, "date", "date", true, here);
                toggle(w, "nextAlarm", "next alarm", false, here);
                break;
            case "termux":
                w.item("connections >", () -> {
                    connectionsFrom = "termux";
                    open(connections());
                });
                w.note(TermuxWidget.direct(activity)
                        ? "Termux opens each one directly (allow it when asked)."
                        : "This Termux takes no commands from other apps: the command is copied "
                                + "and Termux opened, then paste it.");
                break;
            case "world clock":
                for (String zone : WorldClock.zones(activity.theme)) {
                    w.exact("[x] " + Format.city(zone), () -> {
                        List<String> zones = WorldClock.zones(activity.theme);
                        zones.remove(zone);
                        saveZones(zones);
                        apply(here);
                    });
                }
                w.item("[+] add a city >", () -> open(addZone()));
                break;
            case "notices":
                w.item("all notifications >", activity::showNotices);
                break;
            case "media":
                w.item("audio icons .... " + Palette.title(mediaIcons()), () -> {
                    nextMediaIcons();
                    apply(here);
                });
                break;
            default:
                int rows = activity.theme.prefs.getInt("pinnedRows", 6);
                w.item("rows shown ..... " + rows, () -> {
                    activity.theme.prefs.edit().putInt("pinnedRows", rows >= 10 ? 3 : rows + 1).apply();
                    apply(here);
                });
                toggle(w, "pinnedLines", "lines between apps", true, here);
                toggle(w, "pinnedScrollbar", "scrollbar", false, here);
        }
        w.item("< back", () -> activity.widgetPanel(name));
        return w.show();
    }

    /** The widget whose settings led to the connections, for "< back"; null from a terminal's list. */
    private static String connectionsFrom;

    private void backFromConnections() {
        if (connectionsFrom != null) open(widgetSettings(connectionsFrom));
    }

    /** The saved connections, shared by the Termux and terminal widgets. */
    private Dialog connections() {
        Tui w = window("Connections");
        List<Hosts.Host> hosts = TermuxWidget.hosts(activity.theme);
        for (int i = 0; i < hosts.size(); i++) {
            int at = i;
            w.exact(hosts.get(i).name + "  >", () -> open(host(at)));
        }
        w.item("[+] add a connection >", () -> open(hostName(-1, "")));
        w.note("Terminals open \"ssh user@host -p port\" ones themselves; Termux runs any command.");
        w.item("< back", this::backFromConnections);
        return w.show();
    }

    private Dialog terminalSettings(String widget) {
        Theme t = activity.theme;
        Tui w = window("Terminal");
        connectionsFrom = widget;
        w.item("connections >", () -> open(connections()));
        w.item("this phone's key >", () -> open(phoneKey()));
        w.item("known computers >", () -> open(knownHosts()));
        w.stepper("text size", t.prefs.getInt("termText", 12), 1, 7, 24,
                value -> {
                    t.prefs.edit().putInt("termText", value).apply();
                    t.restyled();
                });
        w.note("Hold the terminal for paste, copy and text size; its title row for this panel.");
        w.item("< back", () -> activity.widgetPanel(widget));
        return w.show();
    }

    /** The key this phone logs in with: made and kept in Android's keystore. */
    private Dialog phoneKey() {
        Tui w = window("This phone's key");
        Ssh.Signer key = Terminal.key();
        if (key == null) {
            w.note("Without a key, terminals ask for the password. A key never leaves this phone: "
                    + "add its line to the computers' authorized_keys files instead.");
            w.item("[+] make a key", () -> {
                try {
                    Terminal.makeKey();
                } catch (java.security.GeneralSecurityException e) {
                    toast("Could not make a key: " + e.getMessage());
                }
                open(phoneKey());
            });
        } else {
            String line = Ssh.authorizedKey(key.publicKey(), "intuitile");
            w.note("Add this line to authorized_keys (in .ssh, in your home folder) on each computer:");
            w.note(line);
            w.item("copy the line", () -> {
                android.content.ClipboardManager clip = (android.content.ClipboardManager)
                        activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                clip.setPrimaryClip(android.content.ClipData.newPlainText("ssh key", line));
                toast("Copied");
            });
            w.item("[x] delete the key", () -> {
                try {
                    Terminal.forgetKey();
                } catch (java.security.GeneralSecurityException | java.io.IOException e) {
                    toast("Could not delete it: " + e.getMessage());
                }
                open(phoneKey());
            });
        }
        w.item("< back", this::backFromConnections);
        return w.show();
    }

    /** Server keys accepted so far; forgetting one makes the terminal ask again. */
    private Dialog knownHosts() {
        Tui w = window("Known computers");
        SharedPreferences p = activity.theme.prefs;
        String[] lines = p.getString("knownHosts", "").split("\n");
        boolean any = false;
        for (String line : lines) {
            String[] part = line.split("\t");
            if (part.length != 3) continue;
            any = true;
            w.exact("[x] " + part[0] + "  " + part[1], () -> {
                StringBuilder kept = new StringBuilder();
                for (String other : p.getString("knownHosts", "").split("\n")) {
                    if (!other.isEmpty() && !other.equals(line)) kept.append(other).append('\n');
                }
                p.edit().putString("knownHosts", kept.toString()).apply();
                open(knownHosts());
            });
        }
        if (!any) w.note("None yet: a terminal asks the first time it meets a computer.");
        w.item("< back", this::backFromConnections);
        return w.show();
    }

    private void saveHosts(List<Hosts.Host> all) {
        activity.theme.prefs.edit().putString("hosts", Hosts.save(all)).apply();
    }

    /** One saved connection: rename, change its command, or remove it. */
    private Dialog host(int at) {
        List<Hosts.Host> all = TermuxWidget.hosts(activity.theme);
        if (at >= all.size()) return connections();
        Hosts.Host h = all.get(at);
        Tui w = window(h.name);
        w.item("name  " + h.name, () -> open(hostName(at, h.name)));
        w.item("command  " + h.command, () -> open(hostCommand(at, h.name, h.command)));
        w.item("[x] remove", () -> {
            all.remove(at);
            saveHosts(all);
            apply("connections");
        });
        w.item("< back", () -> open(connections()));
        return w.show();
    }

    /** at -1: a new connection, named first. */
    private Dialog hostName(int at, String name) {
        Tui w = window("Connection name");
        w.input(name, "name, e.g. laptop", typed -> {
            List<Hosts.Host> all = TermuxWidget.hosts(activity.theme);
            if (at < 0) {
                open(hostCommand(-1, typed, "ssh user@host -p 22"));
            } else if (Hosts.valid(typed, all.get(at).command)) {
                all.set(at, new Hosts.Host(typed, all.get(at).command));
                saveHosts(all);
                apply("connections");
            } else {
                toast("A name on one line, up to 40 characters");
            }
        });
        w.item("< back", () -> open(at < 0 ? connections() : host(at)));
        return w.show();
    }

    private Dialog hostCommand(int at, String name, String command) {
        Tui w = window(name + ": command");
        w.note("e.g. ssh user@host -p 22 (terminals and Termux) or mosh user@host (Termux).");
        w.input(command, "ssh user@host", typed -> {
            if (!Hosts.valid(name, typed)) {
                toast("A command on one line, up to 300 characters");
                return;
            }
            List<Hosts.Host> all = TermuxWidget.hosts(activity.theme);
            if (at < 0) all.add(new Hosts.Host(name, typed));
            else all.set(at, new Hosts.Host(name, typed));
            saveHosts(all);
            apply("connections");
        });
        w.item("< back", () -> open(at < 0 ? connections() : host(at)));
        return w.show();
    }

    private void saveZones(List<String> zones) {
        activity.theme.prefs.edit().putString("zones", String.join("\n", zones)).apply();
    }

    /** Type part of a city or region; the list is Android's own, no network needed. */
    private Dialog addZone() {
        Tui w = window("Add a city");
        List<String> zones = new ArrayList<>(), words = new ArrayList<>();
        for (String zone : java.util.TimeZone.getAvailableIDs()) {
            // the others are old aliases and offsets
            if (!zone.equals("UTC") && (zone.indexOf('/') < 0 || zone.startsWith("Etc/")
                    || zone.startsWith("SystemV/"))) continue;
            zones.add(zone);
            words.add(zone.replace('_', ' '));
        }
        EditText field = new EditText(activity);
        field.setTypeface(activity.theme.mono);
        field.setTextSize(16);
        field.setTextColor(activity.theme.fg);
        field.setHintTextColor(activity.theme.dim);
        activity.theme.cursor(field);
        field.setHint(activity.theme.searchHint("city or region"));
        field.setSingleLine(true);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        LinearLayout found = new LinearLayout(activity);
        found.setOrientation(LinearLayout.VERTICAL);
        Dialog[] shown = new Dialog[1];
        Runnable list = () -> {
            found.removeAllViews();
            String typed = field.getText().toString().trim();
            if (typed.length() < 2) return;
            List<Integer> matches = Find.matches(words, typed);
            for (int i : matches.subList(0, Math.min(20, matches.size()))) {
                String zone = zones.get(i);
                TextView row = w.label(words.get(i), activity.theme.fg);
                row.setBackground(activity.theme.pressable());
                row.setOnClickListener(v -> {
                    shown[0].dismiss();
                    List<String> chosen = WorldClock.zones(activity.theme);
                    if (!chosen.contains(zone)) chosen.add(zone);
                    saveZones(chosen);
                    apply("widget:world clock");
                });
                found.addView(row);
            }
            if (matches.isEmpty()) found.addView(w.label("nothing found", activity.theme.dim));
        };
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { list.run(); }
        });
        field.post(field::requestFocus);
        w.view(field);
        w.view(found);
        w.item("< back", () -> open(widgetSettings("world clock")));
        shown[0] = w.show();
        return shown[0];
    }

    private String mediaIcons() {
        return activity.theme.prefs.getString("mediaIcons", MEDIA_ICONS[0]);
    }

    private void nextMediaIcons() {
        int at = Arrays.asList(MEDIA_ICONS).indexOf(mediaIcons());
        activity.theme.prefs.edit()
                .putString("mediaIcons", MEDIA_ICONS[(at + 1) % MEDIA_ICONS.length]).apply();
    }

    /** The bar's modules: order, and which show. */
    private Dialog barModules() {
        Theme t = activity.theme;
        Tui w = window("Bar modules");
        w.note("Tap to show or hide, drag \u2261 to move: the bar changes as you do. The first sits "
                + "on the left. Camera and mic turn red while an app uses them.");
        w.arrange(new Tui.Order() {
            @Override public List<String> keys() { return new ArrayList<>(Tray.order(t)); }
            @Override public String name(String key) { return (Tray.on(t, key) ? "[x] " : "[ ] ") + key; }
            @Override public void move(String key, int by) {
                Pins order = Pins.order(t.prefs.getString("barOrder", ""), Tray.MODULES);
                order.move(key, by);
                t.prefs.edit().putString("barOrder", order.save()).apply();
                activity.redrawBar();
            }
            @Override public void tap(String key) {
                t.prefs.edit().putBoolean("bar:" + key, !Tray.on(t, key)).apply();
                activity.redrawBar();
            }
        });
        boolean across = t.prefs.getString("sliderAxis", "vertical").equals("horizontal");
        w.item("volume, brightness: slide " + (across ? "sideways" : "up / down"), () -> {
            t.prefs.edit().putString("sliderAxis", across ? "vertical" : "horizontal").apply();
            open(barModules());
        });
        String show = t.prefs.getString("weatherShow", "icon");
        String[] shows = {"icon", "both", "temp"};
        w.item("weather ........ " + (show.equals("both") ? "Icon + temp" : Palette.title(show)), () -> {
            int at = Arrays.asList(shows).indexOf(show);
            t.prefs.edit().putString("weatherShow", shows[(at + 1) % shows.length]).apply();
            activity.redrawBar();
            open(barModules());
        });
        boolean f = t.prefs.getString("weatherUnit", "C").equals("F");
        w.item("degrees ........ " + (f ? "\u00b0F" : "\u00b0C"), () -> {
            t.prefs.edit().putString("weatherUnit", f ? "C" : "F").apply();
            activity.redrawBar();
            open(barModules());
        });
        boolean words = t.prefs.getBoolean("barText", false);
        w.item("battery % ...... " + (words ? "Shown" : "Hidden"), () -> {
            t.prefs.edit().putBoolean("barText", !words).apply();
            activity.redrawBar();
            open(barModules());
        });
        if (Tray.on(t, "weather")) w.again("weather place >", activity::askPlace);
        w.item("< back", () -> open(layoutLook()));
        return w.show();
    }

    private Dialog appIcons() {
        Tui w = window("App icons");
        String current = activity.theme.prefs.getString("icons", AppIcons.STYLES[0]);
        for (String style : AppIcons.STYLES) {
            w.item((style.equals(current) ? "(*) " : "( ) ") + style, () -> {
                activity.theme.prefs.edit().putString("icons", style).apply();
                apply("icons");
            });
        }
        w.item("< back", this::up);
        return w.show();
    }

    /** One of a few named options, saved under "key". */
    private Dialog choose(String key, String title, String[] options) {
        Tui w = window(title);
        String current = activity.theme.prefs.getString(key, options[0]);
        for (String option : options) {
            w.item((option.equals(current) ? "(*) " : "( ) ") + option, () -> {
                activity.theme.prefs.edit().putString(key, option).apply();
                apply(key);
            });
        }
        if (key.equals("backing")) w.note("Helps on busy or light wallpapers.");
        w.item("< back", this::up);
        return w.show();
    }

    private Dialog marks() {
        Tui w = window("Notification marks");
        String current = activity.theme.prefs.getString("marks", Marks.STYLES[0]);
        for (String style : Marks.STYLES) {
            String sample = style.equals("off") ? "Off"
                    : Marks.before(style, 20) + "Messages" + Marks.after(style, 20);
            w.item((style.equals(current) ? "(*) " : "( ) ") + sample, () -> {
                activity.theme.prefs.edit().putString("marks", style).apply();
                apply("marks");
            });
        }
        w.note("Marks stay until the app is opened.");
        w.item("< back", this::up);
        return w.show();
    }

    /** Built-in names are capitalised; the user's own are shown as typed. */
    private String shown(String theme) {
        return saved().names().contains(theme) ? theme : Palette.title(theme);
    }

    private Saved saved() {
        return new Saved(activity.theme.prefs.getString("saved", ""));
    }

    private Dialog themes() {
        Tui w = window("Theme");
        Saved own = saved();
        List<String> names = new ArrayList<>(own.names());
        names.addAll(Arrays.asList(Palette.NAMES));
        for (String name : names) {
            boolean current = name.equals(activity.theme.name());
            w.exact((current ? "(*) " : "( ) ") + shown(name), () -> {
                // switching drops unsaved colours, so ask first
                if (activity.theme.modified()) open(keep(name));
                else use(name);
            });
        }
        if (!own.names().isEmpty()) w.item("delete a saved theme >", () -> open(delete()));
        w.item("< back", this::up);
        return w.show();
    }

    private void use(String name) {
        // a theme brings its own background: the picture is set aside (kept, to show again)
        SharedPreferences.Editor edit = activity.theme.prefs.edit().putString("theme", name)
                .remove("wallColour").putBoolean("wallPicture", false);
        for (int i = 0; i < Palette.ROLES.length; i++) edit.remove("colour" + i);
        edit.apply();
        apply("themes");
    }

    private Dialog keep(String next) {
        Tui w = window("Save your colors?");
        w.note("You changed colors and have not saved them.");
        w.item("save them first >", () -> open(saveAs(saved().nextName(), next)));
        w.item("discard and switch", () -> use(next));
        w.item("< back", () -> open(themes()));
        return w.show();
    }

    /** Saves the colours on screen; then switches to "next", or stays on the new theme. */
    private Dialog saveAs(String suggestion, String next) {
        Tui w = window("Save theme");
        w.input(suggestion, "name", name -> {
            Saved own = saved();
            String refusal = own.refusal(name);
            if (refusal != null) {
                toast(refusal);
                open(saveAs(name, next));
                return;
            }
            int[] colours = new int[Palette.ROLES.length];
            for (int i = 0; i < colours.length; i++) colours[i] = activity.theme.colour(i);
            own.put(name, colours);
            activity.theme.prefs.edit().putString("saved", own.text()).apply();
            toast("Saved as " + name);
            use(next == null ? name : next);
        });
        w.item("< back", () -> open(next == null ? colours() : themes()));
        return w.show();
    }

    private Dialog delete() {
        Tui w = window("Delete a saved theme");
        for (String name : saved().names()) {
            w.exact("[x] " + name, () -> open(confirmDelete(name)));
        }
        w.item("< back", () -> open(themes()));
        return w.show();
    }

    private Dialog confirmDelete(String name) {
        Tui w = window("Delete " + name + "?");
        w.item("yes, delete it", () -> {
            Saved own = saved();
            boolean current = name.equals(activity.theme.name());
            // keep what is on screen: it stays as unsaved colours over the default theme
            SharedPreferences.Editor edit = activity.theme.prefs.edit();
            if (current) {
                edit.putString("theme", Palette.NAMES[0]);
                for (int i = 0; i < Palette.ROLES.length; i++) {
                    edit.putInt("colour" + i, activity.theme.colour(i));
                }
            }
            own.remove(name);
            edit.putString("saved", own.text()).apply();
            apply("themes");
        });
        w.item("< back", () -> open(delete()));
        return w.show();
    }

    private Dialog colours() {
        Theme t = activity.theme;
        boolean[] changed = {false};
        Tui w = window("Colors");
        for (int i = 0; i < Palette.ROLES.length; i++) {
            int role = i;
            w.item(Palette.ROLES[role] + "  " + Palette.hex(t.colour(role)), () -> open(pick(role)));
        }
        w.item("solid wallpaper  " + Palette.hex(Wallpaper.solid(t)), () -> open(solid()));
        if (t.modified()) {
            w.item("save as theme >", () -> open(saveAs(saved().nextName(), null)));
        } else {
            w.note("Change a color to save your own theme.");
        }
        return lasting(w, changed, activity.viaLook ? "look" : activity.viaHomeMenu ? "home" : "main",
                activity.currentSpace());
    }

    private Dialog pick(int role) {
        return pick(role, "colors");
    }

    /** One of the theme's colours; "back" is the window to return to. */
    private Dialog pick(int role, String back) {
        Tui w = window(Palette.title(Palette.ROLES[role]));
        Theme t = activity.theme;
        Picker picker = new Picker(activity, t, role);
        w.view(picker);
        if (role == 0) {
            w.slider("Opacity", t.prefs.getInt("fillAlpha", t.prefs.getString("backing", "").equals("frame") ? 60 : 78),
                    value -> {
                        t.prefs.edit().putInt("fillAlpha", value).apply();
                        t.restyled();
                    });
        }
        w.primary("use this color", () -> {
            SharedPreferences.Editor edit = t.prefs.edit().putInt("colour" + role, picker.take());
            // the solid wallpaper follows the widget background only until a color of its own is set
            if (role == 0 && !t.prefs.contains("wallColour")) edit.putInt("wallColour", Wallpaper.solid(t));
            edit.apply();
            apply(back);
        });
        colourButton(w, picker);
        w.item("< back", () -> show(back));
        return w.show();
    }

    /** All text larger or smaller at once; a widget's own size (hold it) still applies on top. */
    private Dialog textSize() {
        Theme t = activity.theme;
        Tui w = window("Text size");
        w.stepper("size %", t.prefs.getInt("textScale", 100), 5, 70, 150, value -> {
            t.prefs.edit().putInt("textScale", value).apply();
            apply("textsize");
        });
        w.note("Every text: widgets, app lists, the bar and menus. A widget made bigger or smaller "
                + "(hold it) keeps that step on top of this.");
        if (t.prefs.getInt("textScale", 100) != 100) {
            w.item("back to 100%", () -> {
                t.prefs.edit().remove("textScale").apply();
                apply("textsize");
            });
        }
        w.item("< back", () -> open(look()));
        return w.show();
    }

    /** "Use this color" filled with the colour being picked, so it is plain to see. */
    private void colourButton(Tui w, Picker picker) {
        TextView button = w.primaryRow;
        if (button == null) return;
        Picker.Change paint = colour -> {
            android.graphics.drawable.GradientDrawable fill = new android.graphics.drawable.GradientDrawable();
            fill.setColor(colour | 0xff000000);
            fill.setStroke(activity.theme.dp(1), activity.theme.fg);
            button.setBackground(fill);
            int text = Palette.light(colour) ? 0xff000000 : 0xffffffff;
            button.setTextColor(text);
            button.setText(Palette.title("use this color") + "   " + Palette.hex(colour));
            button.setTypeface(activity.theme.mono, android.graphics.Typeface.BOLD);
        };
        picker.change = paint;
        paint.changed(picker.colour());
    }

    /** Text styles; the chosen one opens to show its colours and opacity. */
    private Dialog textStyle() {
        Theme t = activity.theme;
        Tui w = window("Text style");
        String current = t.prefs.getString("backing", Theme.BACKINGS[0]);
        for (String option : Theme.BACKINGS) {
            boolean on = option.equals(current);
            boolean more = on && !option.equals("none");
            w.item((on ? "(*) " : "( ) ") + option + (more ? "  \u25be" : ""), () -> {
                if (on) {
                    open(textStyle());
                    return;
                }
                t.prefs.edit().putString("backing", option).apply();
                apply("backing");
            });
            if (!more) continue;
            w.branch();
            if (option.equals("fill") || option.equals("frame")) {
                w.item("fill color ... " + Palette.hex(t.colour(0)) + " >", () -> open(pick(0, "backing")));
                if (option.equals("frame")) {
                    w.item("line color ... " + Palette.hex(t.frame) + " >", () -> open(lineColour("backing")));
                }
                w.slider("Opacity", t.prefs.getInt("fillAlpha", option.equals("frame") ? 60 : 78), value -> {
                    t.prefs.edit().putInt("fillAlpha", value).apply();
                    t.restyled();
                });
            } else {
                w.item("color ........ " + Palette.hex(t.styleColour(option) | 0xff000000) + " >",
                        () -> open(styleColour(option)));
                w.slider("Opacity", t.prefs.getInt(option + "Alpha", 100), value -> {
                    t.prefs.edit().putInt(option + "Alpha", value).apply();
                    apply("backing");
                });
            }
            w.endBranch();
        }
        w.note("Helps on busy or light wallpapers.");
        w.item("< back", this::up);
        return w.show();
    }

    /** The colour of the shadow or the glow. */
    private Dialog styleColour(String style) {
        Theme t = activity.theme;
        Tui w = window(Palette.title(style) + " color");
        Picker picker = new Picker(activity, t, 3, t.styleColour(style) | 0xff000000);
        w.view(picker);
        if (t.prefs.contains(style + "Colour")) {
            w.item("same as the theme", () -> {
                t.prefs.edit().remove(style + "Colour").apply();
                apply("backing");
            });
        }
        w.primary("use this color", () -> {
            t.prefs.edit().putInt(style + "Colour", picker.take()).apply();
            apply("backing");
        });
        colourButton(w, picker);
        w.item("< back", () -> open(textStyle()));
        return w.show();
    }

    private Dialog lineColour() {
        return lineColour("lines");
    }

    private Dialog lineColour(String back) {
        Tui w = window("Line color");
        Picker picker = new Picker(activity, activity.theme, 3, activity.theme.frame);
        w.view(picker);
        if (activity.theme.prefs.contains("lineColour")) {
            w.item("same as the theme", () -> {
                activity.theme.prefs.edit().remove("lineColour").apply();
                apply(back);
            });
        }
        w.primary("use this color", () -> {
            activity.theme.prefs.edit().putInt("lineColour", picker.take()).apply();
            apply(back);
        });
        colourButton(w, picker);
        w.item("< back", () -> show(back));
        return w.show();
    }

    private Dialog wallpaper() {
        Tui w = window("Wallpaper");
        w.item("choose a picture...", () -> {
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
            try {
                activity.startActivityForResult(pick, PICK_WALLPAPER);
            } catch (ActivityNotFoundException e) {
                toast("No file picker on this phone");
            }
        });
        w.item("solid color >", () -> open(solid()));
        if (Wallpaper.file(activity).exists() && !Wallpaper.shown(activity, activity.theme)) {
            w.item("show the picture again", () -> {
                activity.theme.prefs.edit().putBoolean("wallPicture", true).apply();
                apply("wallpaper");
            });
        }
        if (Wallpaper.shown(activity, activity.theme)) {
            w.item("colors from the picture", () -> {
                if (activity.theme.modified()) open(replaceColours());
                else fromPicture();
            });
            shade(w);
            w.item("remove picture", () -> {
                if (!Wallpaper.file(activity).delete()) toast("Could not remove the picture");
                apply("wallpaper");
            });
        } else if (activity.theme.prefs.contains("wallColour")) {
            w.item("use the theme background", () -> {
                activity.theme.prefs.edit().remove("wallColour").apply();
                apply("wallpaper");
            });
        }
        w.item("< back", this::up);
        return w.show();
    }

    private void fromPicture() {
        int[] colours = Wallpaper.colours(activity);
        if (colours == null) {
            toast("Could not read the picture");
            return;
        }
        SharedPreferences.Editor edit = activity.theme.prefs.edit();
        for (int i = 0; i < colours.length; i++) edit.putInt("colour" + i, colours[i]);
        edit.apply();
        toast("Keep them with Colors > Save as theme");
        apply("wallpaper");
    }

    private Dialog replaceColours() {
        Tui w = window("Replace your colors?");
        w.note("You have changed colors that are not saved.");
        w.item("save them first >", () -> open(saveAs(saved().nextName(), null)));
        w.item("replace them", this::fromPicture);
        w.item("< back", () -> open(wallpaper()));
        return w.show();
    }

    /** How strongly the picture is covered by the background colour: 0 to 90%. */
    private void shade(Tui w) {
        Theme t = activity.theme;
        TextView label = new TextView(activity);
        label.setTypeface(t.mono);
        label.setTextSize(16);
        label.setTextColor(t.fg);
        label.setPadding(t.dp(12), t.dp(8), t.dp(12), 0);
        int[] ends = t.barColours();
        SeekBar bar = new SeekBar(activity, ends[0], ends[1]);
        bar.live = true;
        int now = t.prefs.getInt("shade", 40);
        label.setText("Darken picture " + now + "%");
        bar.show(now / 90f);
        bar.listener = fraction -> {
            int value = Math.round(fraction * 90);
            if (value == t.prefs.getInt("shade", 40)) return;
            t.prefs.edit().putInt("shade", value).apply();
            label.setText("Darken picture " + value + "%");
            activity.paintWindow(); // preview behind the window
        };
        w.view(label);
        LinearLayout pad = new LinearLayout(activity);
        pad.setPadding(t.dp(16), 0, t.dp(16), 0);
        pad.addView(bar, new LinearLayout.LayoutParams(-1, t.dp(44)));
        w.view(pad);
    }

    private Dialog solid() {
        Tui w = window("Solid color");
        Picker picker = new Picker(activity, activity.theme, 0, Wallpaper.solid(activity.theme));
        w.view(picker);
        w.primary("use this color", () -> {
            if (Wallpaper.file(activity).exists() && !Wallpaper.file(activity).delete()) {
                toast("Could not remove the picture");
            }
            activity.theme.prefs.edit().putInt("wallColour", picker.take()).apply();
            apply("wallpaper");
        });
        colourButton(w, picker);
        w.item("< back", () -> open(wallpaper()));
        return w.show();
    }

    /** Opens the named window; used again after the screen is rebuilt. */
    void show(String name) {
        // "window" or "window:space"
        String[] part = name.split(":", 2);
        String space = part.length > 1 ? part[1] : "";
        switch (part[0]) {
            case "spaces": open(spaces()); break;
            case "arrangespaces": open(arrangeSpaces()); break;
            case "newspace": open(newSpace()); break;
            case "space": open(space(space)); break;
            case "widgets": open(space.isEmpty() ? spaces() : widgetsOf(space)); break;
            case "themes": open(themes()); break;
            case "marks": open(marks()); break;
            case "lines": open(lines()); break;
            case "gaps": open(gaps()); break;
            case "layout": open(layoutLook()); break;
            case "look": open(look()); break;
            case "search": open(search()); break;
            case "add": open(addWidgets(space)); break;
            case "bar": open(barModules()); break;
            case "item": open(widgetItem(space)); break;
            case "web": open(webSearch()); break;
            case "home": open(home()); break;
            case "font": open(choose("font", "Font", Theme.FONTS)); break;
            case "backing": open(textStyle()); break;
            case "textsize": open(textSize()); break;
            case "icons": open(appIcons()); break;
            case "widget": open(widgetSettings(space)); break;
            case "panel": activity.widgetPanel(space); break;
            case "connections":
                if (!space.isEmpty()) connectionsFrom = space;
                open(connections());
                break;
            case "colors": open(colours()); break;
            case "wallpaper": open(wallpaper()); break;
            default: open(main());
        }
    }

    private void open(Dialog d) {
        activity.track(d);
    }

    private void apply(String reopen) {
        activity.rebuild(reopen, activity.currentSpace());
    }

    private void toast(String message) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
    }
}
