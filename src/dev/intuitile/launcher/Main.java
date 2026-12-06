package dev.intuitile.launcher;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.os.Bundle;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;
import android.service.notification.NotificationListenerService;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.os.SystemClock;
import android.provider.AlarmClock;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Log;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class Main extends Activity {
    /**
     * Text size, chosen under Look: Android's own font scale times this, so every text the
     * launcher draws (widgets, lists, menus) grows or shrinks together.
     */
    @Override protected void attachBaseContext(android.content.Context base) {
        int percent = base.getSharedPreferences("ui", MODE_PRIVATE).getInt("textScale", 100);
        if (percent != 100) {
            android.content.res.Configuration c =
                    new android.content.res.Configuration(base.getResources().getConfiguration());
            c.fontScale = c.fontScale * percent / 100f;
            base = base.createConfigurationContext(c);
        }
        super.attachBaseContext(base);
    }

    private final class App implements Sort.Item {
        /** "component", or "component#serial" for apps of another profile. */
        /** What is shown: the app's own name, tagged if shared, or the user's. */
        String label;
        final String original, id;
        final long installed;
        final ComponentName component;
        final UserHandle user;
        final long serial;
        final boolean work;
        App(String label, ComponentName component, UserHandle user, long installed) {
            this.label = original = label;
            this.component = component;
            this.user = user;
            this.installed = installed;
            serial = users.getSerialNumberForUser(user);
            work = !user.equals(Process.myUserHandle());
            id = component.flattenToString() + (work ? "#" + serial : "");
        }
        String sender() {
            return component.getPackageName() + "#" + serial;
        }
        int unread() {
            Integer n = MediaAccess.counts.get(sender());
            return n == null ? 0 : n;
        }
        int marked() {
            return marks.equals("off") ? 0 : unread();
        }
        @Override public String label() { return label; }
        @Override public long installed() { return installed; }
        @Override public int launches() { return counts.getInt(id, 0); }
        @Override public long opened() { return opened.getLong(id, 0); }
    }

    /** A line of an app list: an app, a note, or a heading that opens and closes. */
    private static final class Row {
        final App app;
        final String text, section;
        Row(App app, String text, String section) {
            this.app = app;
            this.text = text;
            this.section = section;
        }
    }

    /** One page listing the apps of the personal or of the work profile. */
    private final class Drawer {
        /** Which profile's apps it lists; the swipe up list switches between them. */
        boolean work;
        /** Shows the personal / work switch in its header. */
        boolean switchable;
        TextView profile;
        final List<Row> shown = new ArrayList<>();
        TextView notices, fold;
        View page;
        EditText search;
        TextView sortButton;
        TextView keys;
        ListView list;
        BaseAdapter adapter;
        /** Set when this list is a widget in a space: its name there. */
        String widget;
        Drawer(boolean work) { this.work = work; }
    }

    private final List<App> apps = new ArrayList<>();
    private Drawer personal, work;
    /** The list a swipe up opens over the space, and the layer that holds it; null when closed. */
    private Drawer up;
    private FrameLayout upLayer;
    /** App lists placed in spaces as widgets. */
    private final List<Drawer> tiles = new ArrayList<>();
    private LauncherApps launcher;
    private UserManager users;
    private String marks;
    private AppIcons appIcons;
    Theme theme;
    /** The window currently open, if any. */
    private Dialog window;
    private SharedPreferences prefs;
    private Pins pins;
    private SharedPreferences counts;
    /** When each app was last opened from here, kept on this phone only, like the counts. */
    private SharedPreferences opened;
    private SharedPreferences renames;
    private Sort sort;
    private MediaBar media;
    private Pager pager;
    private LinearLayout pinned;
    private Sliders sliders;
    Layout layout;
    /** Whether the settings window in use was reached from the home screen menu. */
    boolean viaHomeMenu;
    /** Whether it was reached from the Look window. */
    boolean viaLook;
    private Widgets widgets;
    SketchView preview;
    /** Set while one of our own screens (or a widget's setup) covers the launcher. */
    boolean stay;
    /** The page of the space chosen as home. */
    private View homeView;
    EditText web;
    private Tray tray;
    /** Fills the space behind the navigation buttons (and the keyboard). */
    private View below;
    private boolean fullscreen;
    private TextView homeNotices;
    private TextView nextAlarm;
    /** The icons of apps with something unread, under the notifications heading. */
    private LinearLayout noticeIcons;
    private HorizontalScrollView noticeRow;
    private LinearLayout barIcons;
    private HorizontalScrollView barRow;
    /** For changing gaps live. */
    private final List<LinearLayout> widgetPages = new ArrayList<>();
    private final List<View> tiledPages = new ArrayList<>();
    private TextView dots;

    private final LauncherApps.Callback packages = new LauncherApps.Callback() {
        @Override public void onPackageAdded(String p, UserHandle u) { loadApps(); }
        @Override public void onPackageRemoved(String p, UserHandle u) { loadApps(); }
        @Override public void onPackageChanged(String p, UserHandle u) {
            appIcons.clear();
            loadApps();
        }
        @Override public void onPackagesAvailable(String[] p, UserHandle u, boolean r) { loadApps(); }
        @Override public void onPackagesUnavailable(String[] p, UserHandle u, boolean r) { loadApps(); }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        theme = new Theme(this);
        MediaAccess.load(this);
        launcher = (LauncherApps) getSystemService(LAUNCHER_APPS_SERVICE);
        users = (UserManager) getSystemService(USER_SERVICE);
        marks = theme.prefs.getString("marks", Marks.STYLES[0]);
        appIcons = new AppIcons(launcher, getResources(), theme, this::redrawIcons);
        prefs = getSharedPreferences("launcher", MODE_PRIVATE);
        counts = getSharedPreferences("launches", MODE_PRIVATE);
        opened = getSharedPreferences("opened", MODE_PRIVATE);
        renames = getSharedPreferences("names", MODE_PRIVATE);
        sort = Sort.valueOf(prefs.getString("sort", Sort.NAME_AZ.name()));

        fullscreen = theme.prefs.getBoolean("fullscreen", false);
        paintWindow();
        LinearLayout root = column();
        tray = null;
        // in fullscreen it replaces Android's status bar; otherwise it can sit below it
        boolean bar = theme.prefs.getBoolean("barLine", true);
        if (fullscreen || bar || theme.prefs.getBoolean("statusLine", false)) {
            tray = newTray(bar);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, dp(32));
            if (bar) {
                // a boxed bar as wide as the widgets, the same over every space
                size.height = dp(36);
                size.leftMargin = size.rightMargin = theme.gap("gapSides");
                size.topMargin = theme.gap("gapTop");
            }
            root.addView(tray, size);
            // the star shows a second row with the apps' icons, only when tapped
            barIcons = new LinearLayout(this);
            barIcons.setGravity(Gravity.CENTER_VERTICAL);
            barRow = iconRow(barIcons);
            GradientDrawable under = theme.box(true, theme.prefs.getBoolean("barFrame", true));
            barRow.setBackground(under);
            LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(-1, -2);
            second.leftMargin = second.rightMargin = size.leftMargin;
            second.topMargin = dp(4);
            root.addView(barRow, second);
        }
        // the strip above the bar is often too thin to aim at an empty spot: holding it works too
        root.setOnLongClickListener(v -> {
            new SettingsMenu(this).show("home");
            return true;
        });
        if (fullscreen) hideUnderAndroids();
        pager = new Pager(this);
        theme.restyle.add(() -> drawDots(pager.page()));
        pager.animate = theme.animations;
        pager.loop = theme.prefs.getBoolean("loopSpaces", false);
        if (!theme.animations) overridePendingTransition(0, 0); // no fade on a rebuild
        personal = new Drawer(false);
        work = new Drawer(true);
        layout = layout(theme);
        widgets = new Widgets(this, theme);
        widgets.cleanUp(layout);
        buildPages();
        pager.listener = page -> {
            drawDots(page);
            Layout.Space space = space(page);
            if (page == home() || space.kind.equals(Layout.BLANK)) {
                resetDrawers();
                Drawer list = listIn(space);
                if (list != null && theme.prefs.getBoolean("drawerKeyboard", true)) openKeyboard(list.search);
            } else if (space.kind.equals(Layout.SEARCH)) openKeyboard(web);
            else if (theme.prefs.getBoolean("drawerKeyboard", true)) {
                openKeyboard((space.kind.equals(Layout.APPS) ? personal : work).search);
            } else {
                hideKeyboard(); // it may be open from the page before
            }
        };
        root.addView(pager, new LinearLayout.LayoutParams(-1, 0, 1));
        dots = text("", 14, theme.dim);
        dots.setGravity(Gravity.CENTER);
        dots.setPadding(0, dp(8), 0, dp(12));
        // GONE, not INVISIBLE: an unseen row would leave an unshaded strip of wallpaper
        dots.setVisibility(theme.on("dots") ? View.VISIBLE : View.GONE);
        root.addView(dots);
        below = new View(this);
        root.addView(below, new LinearLayout.LayoutParams(-1, 0));
        // The window reaches under the navigation buttons so the wallpaper does too.
        // Android then no longer resizes it for the keyboard: both are done here.
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            resize(below, insets.getSystemWindowInsetBottom());
            // without our own status line, keep clear of Android's
            v.setPadding(0, fullscreen ? 0 : insets.getSystemWindowInsetTop(), 0, 0);
            int notch = insets.getStableInsetTop();
            if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                notch = Math.max(notch, insets.getDisplayCutout().getSafeInsetTop());
            }
            if (tray != null && theme.prefs.getBoolean("barLine", true)) {
                // always under Android's status bar and the camera, hidden or not
                LinearLayout.LayoutParams size = (LinearLayout.LayoutParams) tray.getLayoutParams();
                int top = (fullscreen ? notch : 0) + theme.gap("gapTop");
                if (size.topMargin != top) {
                    size.topMargin = top;
                    tray.post(tray::requestLayout);
                }
            } else if (tray != null && fullscreen) {
                resize(tray, Math.max(dp(32), notch));
            }
            return insets;
        });
        // after a settings change, stay on the space that was being edited
        String at = getIntent().getStringExtra("space");
        getIntent().removeExtra("space");
        int first = home();
        for (int i = 0; i < pager.getChildCount(); i++) {
            if (space(i).name.equals(at)) first = i;
        }
        pager.show(first, false);
        drawDots(pager.page());
        setContentView(root);

        launcher.registerCallback(packages);
        showCached();
        loadApps();
        String reopen = getIntent().getStringExtra("settings");
        if (reopen != null) {
            getIntent().removeExtra("settings");
            new SettingsMenu(this).show(reopen);
        }
    }

    /** The saved spaces; the first time, made from the earlier home screen settings. */
    static Layout layout(Theme theme) {
        String saved = theme.prefs.getString("layout", null);
        if (saved != null) return Layout.parse(saved);
        List<String> widgets = new ArrayList<>();
        if (theme.on("notifications")) widgets.add("notices");
        if (theme.prefs.getBoolean("sliders", false)) widgets.add("sliders");
        if (theme.on("clock") || theme.on("date")) widgets.add("clock");
        if (theme.on("media")) widgets.add("media");
        widgets.add("pinned");
        return Layout.starting(theme.prefs.getBoolean("webPage", true), widgets);
    }

    private void buildPages() {
        web = null;
        tiles.clear();
        widgetPages.clear();
        centred.clear();
        tiledPages.clear();
        homeNotices = null;
        nextAlarm = null;
        noticeIcons = null;
        sliders = null;
        media = null;
        pinned = null;
        preview = null;
        homeView = null;
        View firstBlank = null;
        for (Layout.Space s : layout.spaces) {
            if (s.kind.equals(Layout.WORK)) continue; // added once work apps are known
            View page = s.kind.equals(Layout.SEARCH) ? new WebPage(this, theme).build()
                    : s.kind.equals(Layout.APPS) ? drawerPage(personal) : widgetPage(s);
            page.setTag(s);
            pager.addView(page);
            if (s.name.equals(layout.home())) homeView = page;
            if (firstBlank == null && s.kind.equals(Layout.BLANK)) firstBlank = page;
        }
        if (homeView == null) homeView = firstBlank;
    }

    private Layout.Space space(int page) {
        return (Layout.Space) pager.getChildAt(page).getTag();
    }

    private int home() {
        return pager.indexOfChild(homeView);
    }

    boolean onBlankSpace() {
        return space(pager.page()).kind.equals(Layout.BLANK);
    }

    /** The name of the space on screen. */
    String currentSpace() {
        return space(pager.page()).name;
    }

    private static void resize(View v, int height) {
        ViewGroup.LayoutParams size = v.getLayoutParams();
        if (size.height == height) return;
        size.height = height;
        // not during the insets pass itself, which would ignore the request
        v.post(() -> v.setLayoutParams(size));
    }

    /**
     * A swipe from the top shows Android's status bar: ours steps aside rather
     * than showing through it, and a moment later Android's is hidden again.
     */
    @SuppressWarnings("deprecation")
    private void hideUnderAndroids() {
        View decor = getWindow().getDecorView();
        Runnable again = this::paintWindow;
        decor.setOnSystemUiVisibilityChangeListener(flags -> {
            boolean shown = (flags & View.SYSTEM_UI_FLAG_FULLSCREEN) == 0;
            if (tray != null && !theme.prefs.getBoolean("barLine", true)) {
                tray.setVisibility(shown ? View.INVISIBLE : View.VISIBLE);
            }
            decor.removeCallbacks(again);
            if (shown) decor.postDelayed(again, 4000);
        });
    }

    void paintWindow() {
        Window w = getWindow();
        w.setBackgroundDrawable(Wallpaper.background(this, theme));
        int bars = Wallpaper.shown(this, theme) ? theme.bg : Wallpaper.solid(theme);
        w.setStatusBarColor(bars);
        w.setNavigationBarColor(0);
        if (Build.VERSION.SDK_INT >= 29) w.setNavigationBarContrastEnforced(false);
        // dark status and navigation icons on a light background
        int flags = 0;
        if (Palette.light(bars)) {
            flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        if (fullscreen) {
            // our own status line replaces Android's; a swipe from the top still shows that
            flags |= View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
            if (Build.VERSION.SDK_INT >= 28) {
                WindowManager.LayoutParams p = w.getAttributes();
                p.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                w.setAttributes(p);
            }
        }
        flags |= View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
        w.getDecorView().setSystemUiVisibility(flags);
    }

    /** Applies changed settings and returns to the settings window that was open. */
    void rebuild(String reopen, String space) {
        getIntent().putExtra("space", space);
        getIntent().putExtra("settings", reopen);
        recreate();
        if (!theme.animations) overridePendingTransition(0, 0);
    }

    void track(Dialog d) {
        window = d;
    }

    private void closeWindow() {
        if (window != null && window.isShowing()) window.dismiss();
        window = null;
    }

    void askPlace() {
        if (tray != null && tray.weather != null) tray.weather.askCity();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (widgets.result(request, result)) return;
        if (request == SettingsMenu.EXPORT && result == RESULT_OK && data != null) {
            try {
                Transfer.export(this, data.getData());
                Toast.makeText(this, "Settings exported", Toast.LENGTH_SHORT).show();
            } catch (IOException | SecurityException e) {
                Toast.makeText(this, "Export failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }
        if (request == SettingsMenu.IMPORT && result == RESULT_OK && data != null) {
            try {
                new SettingsMenu(this).confirmImport(Transfer.read(this, data.getData()));
            } catch (IOException | SecurityException e) {
                Toast.makeText(this, "Import failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }
        if (request != SettingsMenu.PICK_WALLPAPER || result != RESULT_OK || data == null) return;
        Uri picture = data.getData();
        new Thread(() -> {
            try {
                Wallpaper.save(getApplicationContext(), picture);
                theme.prefs.edit().remove("wallColour").putBoolean("wallPicture", true).apply();
                runOnUiThread(() -> rebuild("wallpaper", currentSpace()));
            } catch (IOException | SecurityException e) {
                runOnUiThread(() -> Toast.makeText(this,
                        "Wallpaper failed: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    @Override protected void onDestroy() {
        TerminalWidget.forget();
        closeWindow();
        appIcons.close();
        launcher.unregisterCallback(packages);
        super.onDestroy();
    }

    /** Home button while the launcher is already in front. */
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        closeWindow();
        closeUp();
        pager.show(home(), true);
        resetDrawers();
    }

    @Override public void onRequestPermissionsResult(int request, String[] names, int[] results) {
        // empty results mean the prompt was interrupted, not answered
        if (tray != null && tray.weather != null && request == StatusRow.LOCATION_REQUEST
                && results.length > 0) {
            tray.weather.onLocationAnswer(results[0] == PackageManager.PERMISSION_GRANTED);
        }
    }

    /** Dialogs and the keyboard can bring the status bar back. */
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && fullscreen) paintWindow();
    }

    @Override protected void onStart() {
        super.onStart();
        stay = false;
        drawAlarm();
        if (sliders != null) sliders.start();
        widgets.start();
        if (preview != null) {
            preview.drawing = SketchActivity.load(this);
            preview.invalidate();
        }
        if (tray != null) tray.start();
        if (media != null) media.start();
        MediaAccess.watcher = () -> runOnUiThread(this::remark);
        if (Build.VERSION.SDK_INT >= 24 && MediaBar.allowed(this)) {
            // the phone's task killer can leave the listener unbound
            NotificationListenerService.requestRebind(new ComponentName(this, MediaAccess.class));
        }
        remark();
    }

    @Override protected void onStop() {
        super.onStop();
        if (sliders != null) sliders.stop();
        widgets.stop();
        if (tray != null) tray.stop();
        // for privacy, the icons are folded away whenever the launcher is left
        if (barRow != null) barRow.setVisibility(View.GONE);
        if (noticeRow != null) noticeRow.setVisibility(View.GONE);
        if (media != null) media.stop();
        MediaAccess.watcher = null;
        if (!stay) {
            closeUp();
            pager.show(home(), false);
            resetDrawers();
        }
    }

    /** A launcher never exits: back returns to the clock. */
    @Override public void onBackPressed() {
        if (closeUp()) return;
        if (TerminalWidget.leave()) return; // a full screen terminal goes back to its tile first
        pager.show(home(), true);
    }

    /** A blank space filled with its widgets, in order. */
    private View widgetPage(Layout.Space space) {
        LinearLayout page = column();
        widgetPages.add(page);
        page.setPadding(theme.gap("gapSides"), theme.gap("gapTop"),
                theme.gap("gapSides"), theme.gap("gapBottom"));
        // a long press on empty space: rows and buttons keep their own
        page.setOnLongClickListener(v -> {
            new SettingsMenu(this).show("home");
            return true;
        });
        doubleTapLocks(page);

        // "fill": from the top gap to the bottom gap on every space, the last
        // widget stretching; "centre": the column sits in the middle
        boolean centred = false;
        if (centred) page.addView(new View(this), new LinearLayout.LayoutParams(-1, 0, 1));
        for (String name : space.widgets) {
            HoldBox box = holdable(space.name, name);
            View last = page.getChildCount() == 0 ? null : page.getChildAt(page.getChildCount() - 1);
            if (beside(name) && last != null) {
                // side by side with the widget before it, as a split in a tiling window manager
                LinearLayout row;
                if (last instanceof HoldBox) {
                    row = new LinearLayout(this);
                    row.setTag(ROW);
                    page.removeView(last);
                    row.addView(last, new LinearLayout.LayoutParams(0, -1, share((String) last.getTag())));
                    page.addView(row, new LinearLayout.LayoutParams(-1, -2));
                } else {
                    row = (LinearLayout) last;
                }
                row.addView(box, new LinearLayout.LayoutParams(0, -1, share(name)));
                continue;
            }
            page.addView(box, new LinearLayout.LayoutParams(-1, -2));
        }
        if (centred) page.addView(new View(this), new LinearLayout.LayoutParams(-1, 0, 1));
        spaceOut(page);
        if (space.widgets.isEmpty()) {
            TextView hint = text("hold to add widgets", 14, theme.dim);
            hint.setGravity(Gravity.CENTER);
            page.addView(hint, centred ? 1 : 0);
        }

        if (hasList(space)) return page; // lists and terminals fill the space and scroll themselves
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(page);
        return scroll;
    }

    private Tray newTray(boolean bar) {
        Tray t = new Tray(this, theme);
        if (bar) {
            t.setBackground(theme.box(true, theme.prefs.getBoolean("barFrame", true)));
        }
        t.setOnLongClickListener(v -> {
            new SettingsMenu(this).show("bar");
            return true;
        });
        t.onSettings = () -> new SettingsMenu(this).typing().show("main");
        t.onSpaces = () -> new SettingsMenu(this).show("spaces");
        t.onStar = () -> {
            barRow.setVisibility(barRow.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
            drawNoticeIcons();
        };
        return t;
    }

    /** Builds the bar again in place: its modules change while their window is open. */
    void redrawBar() {
        if (tray == null) return;
        ViewGroup parent = (ViewGroup) tray.getParent();
        int at = parent.indexOfChild(tray);
        ViewGroup.LayoutParams size = tray.getLayoutParams();
        tray.stop();
        parent.removeView(tray);
        tray = newTray(theme.prefs.getBoolean("barLine", true));
        parent.addView(tray, at, size);
        tray.start();
        tray.unread(unread(null).size());
    }

    /** Gaps changed: spaces, tiled pages and the bar follow at once. */
    void applyGaps() {
        int sides = theme.gap("gapSides"), top = theme.gap("gapTop"), bottom = theme.gap("gapBottom");
        for (LinearLayout page : widgetPages) {
            page.setPadding(sides, top, sides, bottom);
            spaceOut(page);
        }
        for (View around : tiledPages) around.setPadding(sides, top, sides, bottom);
        for (View row : new View[] {tray, barRow}) {
            if (row == null || !theme.prefs.getBoolean("barLine", true)) continue;
            ViewGroup.MarginLayoutParams p = (ViewGroup.MarginLayoutParams) row.getLayoutParams();
            p.leftMargin = p.rightMargin = sides;
            row.setLayoutParams(p);
        }
        getWindow().getDecorView().requestApplyInsets(); // the bar's distance from the top
    }

    static final String ROW = "row";

    /** Whether a widget sits beside the one before it rather than under it. */
    private boolean beside(String name) {
        return theme.prefs.getBoolean("beside:" + name, false);
    }

    /** A widget's part of its row's width, 10 to 90. */
    private int share(String name) {
        return theme.prefs.getInt("share:" + name, 50);
    }

    /** The widgets of one line of a space: a single box, or the boxes of a row. */
    private static List<HoldBox> boxesOf(View unit) {
        List<HoldBox> all = new ArrayList<>();
        if (unit instanceof HoldBox) all.add((HoldBox) unit);
        else if (ROW.equals(unit.getTag())) {
            ViewGroup row = (ViewGroup) unit;
            for (int i = 0; i < row.getChildCount(); i++) all.add((HoldBox) row.getChildAt(i));
        }
        return all;
    }

    /**
     * One gap between neighbours; when filling, the last widget takes what is left.
     * A row of widgets side by side counts as one line.
     */
    private void spaceOut(LinearLayout page) {
        List<View> units = new ArrayList<>();
        for (int i = 0; i < page.getChildCount(); i++) {
            if (!boxesOf(page.getChildAt(i)).isEmpty()) units.add(page.getChildAt(i));
        }
        boolean lists = false;
        for (View u : units) for (HoldBox b : boxesOf(u)) lists |= fills((String) b.getTag());
        // without lists, the tallest line grows into the room that is left
        View tallest = null;
        int most = -1;
        int width = getResources().getDisplayMetrics().widthPixels - 2 * theme.gap("gapSides");
        for (View u : units) {
            if (u instanceof HoldBox && isGap((String) u.getTag())) continue;
            u.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int h = u.getMeasuredHeight();
            for (HoldBox b : boxesOf(u)) {
                if (!b.getTag().equals("pinned")) continue;
                int count = prefs.getString("pins", "").split("\n").length;
                h = Math.max(h, Math.min(count + 1, theme.prefs.getInt("pinnedRows", 6))
                        * Math.round(dp(48) * factor("pinned")));
            }
            if (h > most) {
                most = h;
                tallest = u;
            }
        }
        for (int i = 0; i < units.size(); i++) {
            View unit = units.get(i);
            LinearLayout.LayoutParams up = (LinearLayout.LayoutParams) unit.getLayoutParams();
            up.topMargin = i == 0 ? 0 : theme.gap("gapBetween");
            boolean fill = false;
            for (HoldBox b : boxesOf(unit)) fill |= fills((String) b.getTag());
            // app lists split the room evenly; otherwise the tallest line takes it
            boolean lineStretched = fill || !lists && unit == tallest;
            up.weight = lineStretched ? 1 : 0;
            unit.setLayoutParams(up);
            List<HoldBox> inRow = boxesOf(unit);
            for (int k = 0; k < inRow.size(); k++) {
                HoldBox box = inRow.get(k);
                if (unit != box) {
                    // side by side: the gap between them, and each its share of the width
                    LinearLayout.LayoutParams side = (LinearLayout.LayoutParams) box.getLayoutParams();
                    side.leftMargin = k == 0 ? 0 : theme.gap("gapBetween");
                    side.weight = share((String) box.getTag());
                    side.height = -1;
                    box.setLayoutParams(side);
                }
                spaceOutBox(box, lineStretched || unit != box);
            }
        }
    }

    /** Fits one widget's content to its box; stretched boxes fill their height. */
    private void spaceOutBox(HoldBox box, boolean stretched) {
        View view = box.getChildAt(0);
        // gaps and android widgets size themselves
        if (isGap((String) box.getTag())) return;
        view.getLayoutParams().height = stretched ? -1 : -2;
        if (view instanceof LinearLayout) {
            LinearLayout column = (LinearLayout) view;
            if (stretched && column.getOrientation() == LinearLayout.VERTICAL
                    && !((String) box.getTag()).equals("sketch")) {
                column.setGravity(Gravity.CENTER);
                centreOnPage(box, column);
            } else {
                for (int i = 0; i < column.getChildCount(); i++) column.getChildAt(i).setTranslationY(0);
            }
            // the drawing takes the extra room, not the space under it
            if (((String) box.getTag()).equals("sketch")) {
                View pad = column.getChildAt(column.getChildCount() - 1);
                ((LinearLayout.LayoutParams) pad.getLayoutParams()).weight = stretched ? 1 : 0;
            }
        }
        view.requestLayout();
    }

    /** A widget that opens its size and order panel when held. */
    private HoldBox holdable(String space, String name) {
        HoldBox[] box = new HoldBox[1];
        box[0] = new HoldBox(this, new HoldBox.Hold() {
            @Override public boolean wanted(float y) {
                // pinned apps have their own menu; an unlocked sketch is for drawing
                if (name.equals("pinned") || isList(name)) return false;
                // a terminal takes holds for itself; its title row opens this panel
                if (TerminalWidget.is(name)) return y < dp(30);
                return !name.equals("sketch") || theme.prefs.getBoolean("sketchLocked", true)
                        || y < dp(80);
            }
            @Override public void held() {
                widgetMenu(box[0], name);
            }
        });
        box[0].setTag(name);
        View view = widget(name);
        if (view.getLayoutParams() == null) view.setLayoutParams(new FrameLayout.LayoutParams(-1, -2));
        box[0].addView(view);
        // pinned rows size themselves in drawPins
        if (!sizedByHeight(name) && !name.equals("pinned")) {
            scale(view, factor(name));
            int room = dp(theme.prefs.getInt("pad:" + name, 0));
            view.setPadding(view.getPaddingLeft(), view.getPaddingTop() + room,
                    view.getPaddingRight(), view.getPaddingBottom() + room);
        }
        return box[0];
    }

    private static boolean sizedByHeight(String name) {
        return name.equals("sketch") || name.startsWith("gap:") || isFill(name) || name.startsWith("android:")
                || fills(name);
    }

    private float factor(String name) {
        return 1 + 0.1f * theme.prefs.getInt("size:" + name, 0);
    }

    /** Grows or shrinks text and fixed sizes of a built widget. Hairlines stay. */
    private void scale(View v, float by) {
        if (by == 1) return;
        if (v instanceof TextView) {
            TextView text = (TextView) v;
            text.setTextSize(TypedValue.COMPLEX_UNIT_PX, text.getTextSize() * by);
            text.setMinHeight(Math.round(text.getMinHeight() * by));
            text.setMinWidth(Math.round(text.getMinWidth() * by));
        }
        ViewGroup.LayoutParams p = v.getLayoutParams();
        if (p != null) {
            if (p.height > dp(2)) p.height = Math.round(p.height * by);
            if (p.width > dp(2)) p.width = Math.round(p.width * by);
            v.setLayoutParams(p);
        }
        v.setPadding(v.getPaddingLeft(), Math.round(v.getPaddingTop() * by),
                v.getPaddingRight(), Math.round(v.getPaddingBottom() * by));
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) scale(group.getChildAt(i), by);
        }
    }

    /** One step bigger or smaller, shown at once. */
    private void step(HoldBox box, String name, int direction) {
        if (name.startsWith("android:")) {
            int id = Integer.parseInt(name.substring(8));
            widgets.resize(id, 40 * direction);
            View view = ((ViewGroup) box.getChildAt(0)).getChildAt(0);
            view.getLayoutParams().height = widgets.height(id);
            view.requestLayout();
        } else if (name.equals("sketch")) {
            int most = getResources().getDisplayMetrics().heightPixels - dp(200);
            int height = Math.max(dp(120), Math.min(most, SketchWidget.height(this, theme) + dp(50 * direction)));
            theme.prefs.edit().putInt("sketchHeight", height).apply();
            preview.getLayoutParams().height = height;
            preview.requestLayout();
        } else if (isGap(name)) {
            int height = Math.max(4, Math.min(480, gapHeight(name) + 12 * direction));
            theme.prefs.edit().putInt("size:" + name, height).apply();
            box.getChildAt(0).getLayoutParams().height = dp(height);
            box.getChildAt(0).requestLayout();
        } else {
            float before = factor(name);
            int now = Math.max(-3, Math.min(8, theme.prefs.getInt("size:" + name, 0) + direction));
            theme.prefs.edit().putInt("size:" + name, now).apply();
            if (name.equals("pinned")) {
                drawPins();
                pinned.requestLayout();
            }
            else scale(box.getChildAt(0), factor(name) / before);
        }
    }

    /** More or less room above and below the content; the text keeps its size. */
    private void pad(HoldBox box, String name, int direction) {
        int before = theme.prefs.getInt("pad:" + name, 0);
        int now = Math.max(0, Math.min(96, before + 6 * direction));
        theme.prefs.edit().putInt("pad:" + name, now).apply();
        View v = box.getChildAt(0);
        int by = dp(now) - dp(before);
        v.setPadding(v.getPaddingLeft(), v.getPaddingTop() + by, v.getPaddingRight(), v.getPaddingBottom() + by);
    }

    private boolean hasBeside(Layout.Space space) {
        for (String w : space.widgets) if (beside(w)) return true;
        return false;
    }

    /** A widget's part of its row's width, at once. */
    private void widen(HoldBox box, String name, int by) {
        int now = Math.max(10, Math.min(90, share(name) + by));
        theme.prefs.edit().putInt("share:" + name, now).apply();
        LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) box.getLayoutParams();
        p.weight = now;
        box.setLayoutParams(p);
    }

    /** Stretched widgets whose content is kept at the middle of the space. */
    private final java.util.Set<View> centred = new java.util.HashSet<>();

    /**
     * A stretched widget's content sits at the middle of the space, not of its own box, so the
     * clock stays where it is when widgets are added above or below it; never outside its box.
     */
    private void centreOnPage(HoldBox box, LinearLayout column) {
        if (!centred.add(column)) return;
        column.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> v.post(() -> centre(column)));
    }

    private void centre(LinearLayout column) {
        View page = column;
        while (!widgetPages.contains(page) && page.getParent() instanceof View) page = (View) page.getParent();
        boolean stretched = column.getLayoutParams() != null && column.getLayoutParams().height == -1;
        int content = 0;
        for (int i = 0; i < column.getChildCount(); i++) {
            View child = column.getChildAt(i);
            if (child.getVisibility() == View.GONE) continue;
            ViewGroup.MarginLayoutParams m = (ViewGroup.MarginLayoutParams) child.getLayoutParams();
            content += child.getHeight() + m.topMargin + m.bottomMargin;
        }
        int inside = column.getHeight() - column.getPaddingTop() - column.getPaddingBottom();
        float shift = 0;
        if (stretched && widgetPages.contains(page) && inside > content) {
            int[] at = new int[2], from = new int[2];
            page.getLocationOnScreen(at);
            column.getLocationOnScreen(from);
            float middle = at[1] + page.getPaddingTop()
                    + (page.getHeight() - page.getPaddingTop() - page.getPaddingBottom()) / 2f;
            float own = from[1] + column.getPaddingTop() + inside / 2f;
            float room = (inside - content) / 2f;
            shift = Math.max(-room, Math.min(room, middle - own));
        }
        for (int i = 0; i < column.getChildCount(); i++) column.getChildAt(i).setTranslationY(shift);
    }

    /** In dp. */
    private int gapHeight(String name) {
        return theme.prefs.getInt("size:" + name, 24);
    }

    /** Moves a widget one place and keeps the screen in step with the saved order. */
    private void shiftOnScreen(HoldBox box, String name, int by) {
        Layout.Space space = layout.where(name);
        int at = space.widgets.indexOf(name);
        if (at + by < 0 || at + by >= space.widgets.size()) return;
        layout.shift(name, by);
        theme.prefs.edit().putString("layout", layout.text()).apply();
        if (box.getParent() instanceof ViewGroup && ROW.equals(((ViewGroup) box.getParent()).getTag())
                || hasBeside(space)) {
            // rows are made while building: build again, with the panel open
            rebuild("panel:" + name, space.name);
            return;
        }
        LinearLayout page = (LinearLayout) box.getParent();
        int index = page.indexOfChild(box);
        page.removeView(box);
        page.addView(box, index + by);
        spaceOut(page);
    }

    /** At the bottom and without shading, so that the changes can be watched. */
    private void widgetMenu(HoldBox box, String name) {
        Layout.Space space = layout.where(name);
        if (space == null) return;
        Tui w = new Tui(this, theme, widgets.label(name));
        if (!fills(name)) { // lists and terminals always fill their space
            w.again("[+] bigger", () -> step(box, name, 1));
            w.again("[-] smaller", () -> step(box, name, -1));
        }
        if (!sizedByHeight(name) && !name.equals("pinned")) {
            w.again("[+] taller", () -> pad(box, name, 1));
            w.again("[-] shorter", () -> pad(box, name, -1));
        }
        if (space.widgets.indexOf(name) > 0) {
            boolean side = beside(name);
            w.item((side ? "[x] " : "[ ] ") + "beside the one before", () -> {
                theme.prefs.edit().putBoolean("beside:" + name, !side).apply();
                rebuild("panel:" + name, space.name);
            });
        }
        if (box.getParent() instanceof ViewGroup && ROW.equals(((ViewGroup) box.getParent()).getTag())) {
            w.again("[>] wider", () -> widen(box, name, 10));
            w.again("[<] narrower", () -> widen(box, name, -10));
        }
        w.again("[^] move up", () -> shiftOnScreen(box, name, -1));
        w.again("[v] move down", () -> shiftOnScreen(box, name, 1));
        if (SettingsMenu.hasSettings(name)) {
            w.item("settings >", () -> new SettingsMenu(this).show("widget:" + name));
        }
        w.item("[x] remove", () -> {
            layout.take(name);
            theme.prefs.edit().putString("layout", layout.text()).apply();
            rebuild(null, space.name);
        });
        w.item("[ back ]", () -> rebuild(null, space.name));
        track(w.atBottom().show());
    }

    /** The hold panel of a widget, found again after the screen was rebuilt. */
    void widgetPanel(String name) {
        Layout.Space space = layout.where(name);
        if (space == null) return;
        for (int i = 0; i < pager.getChildCount(); i++) {
            View page = pager.getChildAt(i);
            if (page.getTag() != space) continue;
            View box = page.findViewWithTag(name);
            if (box instanceof HoldBox) widgetMenu((HoldBox) box, name);
        }
    }

    private View widget(String name) {
        if (name.startsWith("android:")) return androidWidget(Integer.parseInt(name.substring(8)));
        if (name.startsWith("pending:")) {
            TextView set = button("set up: " + widgets.label(name));
            set.setOnClickListener(v -> widgets.restore(name, layout.where(name).name));
            return set;
        }
        if (isFill(name)) {
            // a gap drawn as a widget is: the widget background (and frame) with nothing in it
            View fill = new View(this);
            fill.setMinimumHeight(0);
            fill.setBackground(theme.widgetBox());
            fill.setLayoutParams(new FrameLayout.LayoutParams(-1, dp(gapHeight(name))));
            fill.setContentDescription("Filled gap");
            return fill;
        }
        if (name.startsWith("gap:")) {
            // empty, but it has a size and can be held like any widget
            View gap = new View(this);
            gap.setMinimumHeight(0);
            gap.setLayoutParams(new FrameLayout.LayoutParams(-1, dp(gapHeight(name))));
            gap.setContentDescription("Gap");
            return gap;
        }
        if (TerminalWidget.is(name)) return TerminalWidget.build(this, theme, name);
        switch (name) {
            case "apps tiled":
            case "work tiled":
                Drawer tile = new Drawer(name.equals("work tiled"));
                tile.widget = name;
                tiles.add(tile);
                return drawerPage(tile);
            case "termux":
                return TermuxWidget.build(this, theme);
            case "world clock":
                return WorldClock.build(this, theme);
            case "sketch":
                return new SketchWidget(this, theme).build();
            case "notices":
                LinearLayout notices = new LinearLayout(this);
                notices.setOrientation(LinearLayout.VERTICAL);
                notices.setGravity(Gravity.CENTER_HORIZONTAL);
                notices.setBackground(theme.widgetBox());
                homeNotices = text("", 15, theme.fg);
                homeNotices.setGravity(Gravity.CENTER);
                homeNotices.setMinHeight(dp(48));
                homeNotices.setBackground(theme.pressable());
                // the icons show only when asked for: nobody glancing sees which apps
                homeNotices.setOnClickListener(v -> {
                    if (unread(null).isEmpty()) {
                        showNotices();
                        return;
                    }
                    noticeRow.setVisibility(noticeRow.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
                    drawNoticeIcons();
                });
                notices.addView(homeNotices, new LinearLayout.LayoutParams(-1, -2));
                noticeIcons = new LinearLayout(this);
                noticeIcons.setGravity(Gravity.CENTER_VERTICAL);
                noticeRow = iconRow(noticeIcons);
                LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(-2, -2);
                row.bottomMargin = dp(6);
                notices.addView(noticeRow, row);
                return notices;
            case "sliders":
                sliders = new Sliders(this, theme);
                sliders.setBackground(theme.widgetBox());
                return sliders;
            case "clock":
                LinearLayout time = new LinearLayout(this);
                time.setOrientation(LinearLayout.VERTICAL);
                boolean seconds = theme.prefs.getBoolean("clockSeconds", false);
                if (theme.on("clock")) {
                    time.addView(clock(seconds ? "HH:mm:ss" : "HH:mm", seconds ? "h:mm:ss" : "h:mm",
                            56, theme.fg));
                }
                if (theme.on("date")) time.addView(clock("EEE, MMM d", "EEE, MMM d", 16, theme.dim));
                if (theme.prefs.getBoolean("nextAlarm", false)) {
                    nextAlarm = text("", 14, theme.dim);
                    nextAlarm.setGravity(Gravity.CENTER);
                    drawAlarm();
                    time.addView(nextAlarm);
                }
                time.setBackground(theme.widgetBox());
                time.setPadding(0, dp(4), 0, dp(8));
                time.setContentDescription("Open the clock app");
                time.setOnClickListener(v -> openClock());
                return time;
            case "media":
                media = new MediaBar(this, theme);
                media.setBackground(theme.widgetBox());
                media.setPadding(dp(8), 0, dp(8), 0);
                return media;
            case "apps button":
            case "work button":
                boolean ofWork = name.equals("work button");
                TextView open = button("");
                open.setText(theme.searchHint(ofWork ? "Work apps" : "Apps"));
                open.setOnClickListener(v -> findApp(ofWork));
                return open;
            default:
                return pinnedBox();
        }
    }

    private View androidWidget(int id) {
        View view = widgets.view(id);
        if (view == null) {
            TextView gone = button("widget unavailable");
            gone.setTextColor(theme.dim);
            return gone;
        }
        FrameLayout box = new FrameLayout(this);
        box.setBackground(theme.widgetBox());
        box.addView(view, new FrameLayout.LayoutParams(-1, widgets.height(id)));
        return box;
    }

    /** Call before opening a screen that should return to the same space. */
    void stayHere() {
        stay = true;
    }

    Widgets widgets() {
        return widgets;
    }

    /** Android's request for the alarm list is answered by the default clock app. */
    private void openClock() {
        try {
            startActivity(new Intent(AlarmClock.ACTION_SHOW_ALARMS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, "No clock app found: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    /** The time of the next alarm, as set in any clock app. Needs no permission. */
    private void drawAlarm() {
        if (nextAlarm == null) return;
        AlarmManager.AlarmClockInfo next =
                ((AlarmManager) getSystemService(ALARM_SERVICE)).getNextAlarmClock();
        String format = android.text.format.DateFormat.is24HourFormat(this) ? "EEE HH:mm" : "EEE h:mm a";
        nextAlarm.setText(next == null ? "no alarm"
                : "alarm " + android.text.format.DateFormat.format(format, next.getTriggerTime()));
    }

    /** A one line widget that does something when tapped. */
    private TextView button(String label) {
        TextView v = text(label, 15, theme.fg);
        v.setGravity(Gravity.CENTER);
        v.setMinHeight(dp(48));
        Drawable box = theme.widgetBox();
        v.setBackground(box == null ? theme.pressable()
                : new LayerDrawable(new Drawable[] {box, theme.pressable()}));
        return v;
    }

    private View pinnedBox() {
        pinned = column();
        pinned.setShowDividers(theme.prefs.getBoolean("pinnedLines", true)
                ? LinearLayout.SHOW_DIVIDER_MIDDLE : LinearLayout.SHOW_DIVIDER_NONE);
        GradientDrawable divider = new GradientDrawable();
        divider.setColor(theme.frame);
        divider.setSize(-1, theme.stroke);
        pinned.setDividerDrawable(divider);
        LinearLayout lines = pinned;
        theme.restyle.add(() -> {
            divider.setSize(-1, theme.stroke);
            lines.setDividerDrawable(divider); // measured again
        });
        GradientDrawable box = theme.box(theme.filled(), theme.frames());
        ScrollView scroll = new ScrollView(this) {
            @Override protected void onMeasure(int width, int height) {
                int rows = theme.prefs.getInt("pinnedRows", 6);
                int most = rows * Math.round(dp(48) * factor("pinned")) + (rows - 1) + 2 * dp(1);
                // stretched to the bottom of the space, the height is already decided
                super.onMeasure(width, MeasureSpec.getMode(height) == MeasureSpec.EXACTLY
                        ? height : MeasureSpec.makeMeasureSpec(most, MeasureSpec.AT_MOST));
            }
        };
        // lets it scroll inside the page, which scrolls too; sideways swipes still change space
        scroll.setNestedScrollingEnabled(true);
        // optional: a bar on the right, always shown, as in the menus
        boolean bar = theme.prefs.getBoolean("pinnedScrollbar", false);
        scroll.setVerticalScrollBarEnabled(bar);
        if (bar) {
            scroll.setScrollbarFadingEnabled(false);
            scroll.setVerticalScrollbarPosition(View.SCROLLBAR_POSITION_RIGHT);
            scroll.setScrollBarSize(dp(4));
            scroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
            if (Build.VERSION.SDK_INT >= 29) {
                scroll.setVerticalScrollbarThumbDrawable(new ColorDrawable(theme.fg));
                scroll.setVerticalScrollbarTrackDrawable(new ColorDrawable(theme.press));
            }
        }
        scroll.setBackground(box);
        scroll.setPadding(dp(1), dp(1), dp(1), dp(1));
        scroll.addView(pinned);
        if (pins != null) drawPins();
        return scroll;
    }

    /** The apps list as a window: type to narrow it down, tap to open. */
    private void findApp(boolean ofWork) {
        Tui w = new Tui(this, theme, ofWork ? "Work apps" : "Apps").limit(7);
        EditText field = new EditText(this);
        field.setTypeface(theme.mono);
        field.setTextSize(16);
        theme.cursor(field);
        field.setTextColor(theme.fg);
        field.setHintTextColor(theme.dim);
        field.setHint(theme.searchHint("search"));
        field.setSingleLine(true);
        field.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        LinearLayout found = new LinearLayout(this);
        found.setOrientation(LinearLayout.VERTICAL);
        List<App> shown = new ArrayList<>();
        Runnable list = () -> {
            String q = field.getText().toString().trim().toLowerCase(Locale.getDefault());
            shown.clear();
            found.removeAllViews();
            for (App a : apps) {
                String names = (a.label + "\n" + a.original).toLowerCase(Locale.getDefault());
                if (a.work == ofWork && names.contains(q)) shown.add(a);
            }
            Collections.sort(shown, sort.order());
            for (App a : shown) {
                TextView row = row();
                row.setText(marked(a));
                row.setTextSize(16);
                row.setBackground(theme.pressable());
                row.setOnClickListener(v -> {
                    w.dialog.dismiss();
                    launch(a);
                });
                found.addView(row);
            }
            if (shown.isEmpty()) found.addView(text("  nothing found", 14, theme.dim));
        };
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { list.run(); }
        });
        field.setOnEditorActionListener((v, action, event) -> {
            if (!shown.isEmpty()) {
                w.dialog.dismiss();
                launch(shown.get(0));
            }
            return true;
        });
        list.run();
        w.view(field);
        w.view(found);
        track(w.show());
    }

    /** Two taps on empty space of this page turn the screen off. */
    void doubleTapLocks(View page) {
        if (Build.VERSION.SDK_INT < 28 || !theme.prefs.getBoolean("doubleTap", true)) return;
        GestureDetector taps = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDoubleTap(MotionEvent e) {
                if (!LockService.lock()) askToEnableLock();
                return true;
            }
        });
        page.setClickable(true); // so that the whole gesture arrives here
        // false: the page still handles its long press
        page.setOnTouchListener((v, e) -> {
            taps.onTouchEvent(e);
            return false;
        });
    }

    private void askToEnableLock() {
        Tui w = new Tui(this, theme, "Double tap to lock");
        w.note("Android needs the launcher's lock service switched on under Accessibility. "
                + "It can only lock the screen.");
        w.item("open accessibility settings >", () -> {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "Cannot open it: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
        w.item("turn double tap off", () -> {
            theme.prefs.edit().putBoolean("doubleTap", false).apply();
            recreate();
        });
        w.item("[ back ]", () -> {});
        track(w.show());
    }

    private View drawerPage(Drawer drawer) {
        LinearLayout page = column();
        page.setPadding(0, dp(24), 0, 0); // keeps search and gear clear of the status bar
        page.setBackgroundColor(theme.scrim());
        EditText search = new EditText(this);
        drawer.search = search;
        search.setTypeface(theme.mono);
        search.setTextSize(20);
        theme.cursor(search);
        search.setTextColor(theme.fg);
        search.setHintTextColor(theme.fg);
        search.setTypeface(theme.mono, Typeface.BOLD);
        theme.style(search);
        search.setHint(theme.searchHint(drawer.work ? "Work" : "All Apps"));
        search.setBackground(null);
        search.setSingleLine(true);
        search.setPadding(dp(16), dp(18), dp(8), dp(14));
        // a wide font or a large text size: the hint gets smaller rather than run under the buttons
        float full = search.getTextSize();
        search.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol) fitHint(search, full);
        });
        search.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { filter(drawer); }
        });
        search.setOnEditorActionListener((v, action, event) -> {
            for (Row r : drawer.shown) {
                if (r.app != null) {
                    launch(r.app);
                    break;
                }
            }
            return true;
        });
        TextView sortButton = text("", 16, theme.fg);
        drawer.sortButton = sortButton;
        sortButton.setGravity(Gravity.CENTER);
        sortButton.setMinWidth(dp(48));
        sortButton.setPadding(dp(4), 0, dp(4), 0);
        sortButton.setBackground(theme.pressable());
        sortButton.setContentDescription("Sort apps");
        sortButton.setOnClickListener(v -> chooseSort());
        sortButton.setText(sort.tag + " \u2195");
        LinearLayout header = new LinearLayout(this);
        header.addView(search, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(sortButton, new LinearLayout.LayoutParams(-2, -1));
        TextView fold = text("", 22, theme.fg);
        fold.setTypeface(theme.icons);
        fold.setGravity(Gravity.CENTER);
        fold.setBackground(theme.pressable());
        fold.setOnClickListener(v -> foldAll(!prefs.getBoolean("allFolded", false)));
        drawer.fold = fold;
        header.addView(fold, new LinearLayout.LayoutParams(dp(40), -1));
        if (drawer.switchable && hasWorkApps()) {
            // one list for both profiles: the icon says which one is shown, a tap switches
            TextView profile = text("", 20, theme.fg);
            profile.setTypeface(theme.icons);
            profile.setGravity(Gravity.CENTER);
            profile.setBackground(theme.pressable());
            drawer.profile = profile;
            drawProfile(drawer);
            profile.setOnClickListener(v -> {
                drawer.work = !drawer.work;
                drawProfile(drawer);
                filter(drawer);
                if (drawer.list != null) drawer.list.setSelection(0);
            });
            header.addView(profile, new LinearLayout.LayoutParams(dp(44), -1));
        }
        TextView keys = text("", 24, theme.fg);
        keys.setTypeface(theme.icons);
        keys.setGravity(Gravity.CENTER);
        keys.setBackground(theme.pressable());
        drawer.keys = keys;
        drawKeys(drawer);
        keys.setOnClickListener(v -> {
            boolean on = !theme.prefs.getBoolean("drawerKeyboard", true);
            theme.prefs.edit().putBoolean("drawerKeyboard", on).apply();
            for (Drawer d : drawers()) drawKeys(d);
            if (on) openKeyboard(drawer.search);
            else hideKeyboard();
        });
        header.addView(keys, new LinearLayout.LayoutParams(dp(44), -1));
        TextView gear = text(Format.glyph(0xF0493), 22, theme.fg);
        gear.setTypeface(theme.icons);
        gear.setGravity(Gravity.CENTER);
        gear.setBackground(theme.pressable());
        gear.setContentDescription("Settings");
        gear.setOnClickListener(v -> {
            hideKeyboard();
            new SettingsMenu(this).typing().show("main");
        });
        header.addView(gear, new LinearLayout.LayoutParams(dp(44), -1));
        View above = new View(this);
        above.setBackgroundColor(theme.frame);
        page.addView(above, new LinearLayout.LayoutParams(-1, theme.stroke));
        theme.line(above);
        page.addView(header);
        View rule = new View(this);
        rule.setBackgroundColor(theme.frame);
        page.addView(rule, new LinearLayout.LayoutParams(-1, theme.stroke));
        theme.line(rule);

        // stays put above the list, whatever the order or the scroll position
        TextView notices = row();
        notices.setOnClickListener(v -> toggle("notifications"));
        drawer.notices = notices;
        notices.setBackground(theme.pressable());
        page.addView(notices);

        List<Row> shown = drawer.shown;
        BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View old, ViewGroup parent) {
                TextView view = old != null ? (TextView) old : row();
                Row r = shown.get(i);
                if (r.app != null) {
                    view.setText(marked(r.app));
                    view.setTextColor(theme.fg);
                    icon(view, r.app);
                } else {
                    view.setText(r.text);
                    view.setTextColor(theme.dim);
                    view.setCompoundDrawables(null, null, null, null);
                }
                return view;
            }
        };
        ListView list = new ListView(this);
        drawer.adapter = adapter;
        drawer.list = list;
        list.setAdapter(adapter);
        if (theme.prefs.getBoolean("listLines", false)) {
            list.setDivider(new ColorDrawable(theme.frame));
            // one physical pixel at the thinnest setting
            Runnable thick = () -> list.setDividerHeight(
                    theme.prefs.getInt("lineWidth", 1) == 1 ? 1 : theme.stroke);
            thick.run();
            theme.restyle.add(thick);
        } else {
            list.setDivider(null);
        }
        list.setSelector(theme.pressable());
        list.setVerticalScrollBarEnabled(true);
        list.setScrollbarFadingEnabled(false);
        list.setVerticalScrollbarPosition(View.SCROLLBAR_POSITION_RIGHT);
        if (Build.VERSION.SDK_INT >= 29) {
            list.setVerticalScrollbarThumbDrawable(new ColorDrawable(theme.fg));
            list.setVerticalScrollbarTrackDrawable(new ColorDrawable(theme.press));
        }
        list.setOnItemClickListener((AdapterView<?> p, View v, int i, long id) -> {
            Row r = shown.get(i);
            if (r.app != null) launch(r.app);
            else if (r.section != null) toggle(r.section);
        });
        list.setOnItemLongClickListener((p, v, i, id) -> {
            if (shown.get(i).app != null) appMenu(shown.get(i).app, false, drawer);
            return true;
        });
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView v, int s) {
                if (s == SCROLL_STATE_TOUCH_SCROLL) hideKeyboard();
            }
            @Override public void onScroll(AbsListView v, int a, int b, int c) {}
        });
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        if (drawer.widget != null) {
            // a widget sits inside the space's own gaps: only the frame
            above.setVisibility(View.GONE);
            framed(page);
            drawer.page = page;
            return page;
        }
        if (!tiled()) theme.restyle.add(() -> page.setBackgroundColor(theme.scrim()));
        drawer.page = tiled() ? window(page, above) : page;
        return drawer.page;
    }

    boolean tiled() {
        return theme.prefs.getString("drawer", "full").equals("tiled");
    }

    private void framed(LinearLayout page) {
        boolean frames = theme.frames();
        page.setBackground(theme.box(true, frames));
        Runnable inside = () -> {
            int in = frames ? theme.stroke : 0;
            page.setPadding(in, in, in, in);
        };
        inside.run();
        theme.restyle.add(inside);
    }

    /** A page as a tiled window: a border, with the wallpaper around it. */
    View window(LinearLayout page, View topLine) {
        if (topLine != null) topLine.setVisibility(View.GONE);
        framed(page);
        FrameLayout around = new FrameLayout(this);
        tiledPages.add(around);
        int side = theme.gap("gapSides"); // as wide as the widgets and the bar
        around.setPadding(side, theme.gap("gapTop"), side, theme.gap("gapBottom"));
        around.addView(page);
        return around;
    }

    private void drawKeys(Drawer drawer) {
        if (drawer.keys == null) return;
        boolean on = theme.prefs.getBoolean("drawerKeyboard", true);
        drawer.keys.setText(Format.glyph(on ? 0xF030C : 0xF0310));
        drawer.keys.setTextColor(on ? theme.fg : theme.dim);
        drawer.keys.setContentDescription(on ? "Keyboard opens by itself" : "Keyboard stays closed");
        drawer.keys.invalidate();
    }

    private void icon(TextView row, App app) {
        row.setCompoundDrawables(
                appIcons.get(app.id, app.component, app.user, app.label), null, null, null);
        row.setCompoundDrawablePadding(dp(16));
    }

    private final Runnable showIcons = () -> {
        for (Drawer d : drawers()) if (d.adapter != null) d.adapter.notifyDataSetChanged();
        if (pins != null) drawPins();
        drawNoticeIcons();
    };

    /** Several icons arriving together redraw the lists once. */
    private void redrawIcons() {
        pager.removeCallbacks(showIcons);
        pager.postDelayed(showIcons, 50);
    }

    /** The app's name with its notification mark in red. */
    private CharSequence marked(App app) {
        int n = app.marked();
        if (n == 0) return app.label;
        String before = Marks.before(marks, n), after = Marks.after(marks, n);
        SpannableString s = new SpannableString(before + app.label + after);
        int red = Palette.light(theme.bg) ? 0xffc62828 : 0xffff5f5f;
        s.setSpan(new ForegroundColorSpan(red), 0, before.length(), 0);
        s.setSpan(new ForegroundColorSpan(red), s.length() - after.length(), s.length(), 0);
        return s;
    }

    /** The work page exists only while there are work apps. */
    /** The work page exists only while there are work apps. */
    private void syncWorkPage() {
        boolean wanted = false;
        for (App a : apps) wanted |= a.work;
        int index = 0;
        Layout.Space space = null;
        for (Layout.Space s : layout.spaces) {
            if (s.kind.equals(Layout.WORK)) {
                space = s;
                break;
            }
            index++;
        }
        boolean present = work.page != null && work.page.getParent() == pager;
        int at = pager.page();
        View on = pager.getChildAt(at);
        if (space != null && wanted && !present) {
            if (work.page == null) drawerPage(work);
            work.page.setTag(space);
            pager.addView(work.page, Math.min(index, pager.getChildCount()));
            if (space.name.equals(layout.home())) {
                boolean wasHome = on == homeView;
                homeView = work.page;
                if (wasHome) on = homeView;
            }
        } else if (!wanted && present) {
            if (homeView == work.page) homeView = pager.getChildAt(index == 0 ? 1 : 0);
            if (on == work.page) on = homeView;
            pager.removeView(work.page);
        }
        // stay on the same page although positions may have moved
        pager.show(pager.indexOfChild(on), false);
        drawDots(pager.page());
    }

    /** The list from last time, so a cold start is not empty while labels are read. */
    private void showCached() {
        for (String line : getSharedPreferences("cache", MODE_PRIVATE).getString("apps", "").split("\n")) {
            String[] part = line.split("\t", 3);
            if (part.length != 3) continue;
            String[] id = part[0].split("#", 2);
            UserHandle user = id.length == 1 ? Process.myUserHandle()
                    : users.getUserForSerialNumber(Long.parseLong(id[1]));
            ComponentName name = ComponentName.unflattenFromString(id[0]);
            if (user != null && name != null) {
                apps.add(new App(part[2], name, user, Long.parseLong(part[1])));
            }
        }
        name();
        if (apps.isEmpty() || !prefs.contains("pins")) return;
        pins = new Pins(prefs.getString("pins", ""));
        drawPins();
        syncWorkPage();
        refilter();
    }

    /** Tags shared names, separately per profile, then applies the user's renames. */
    private void name() {
        for (boolean isWork : new boolean[] {false, true}) {
            List<App> profile = new ArrayList<>();
            List<Names.Entry> entries = new ArrayList<>();
            for (App a : apps) {
                if (a.work != isWork) continue;
                profile.add(a);
                entries.add(new Names.Entry(a.original, a.component.getPackageName()));
            }
            List<String> names = Names.distinct(entries);
            for (int i = 0; i < profile.size(); i++) {
                App a = profile.get(i);
                a.label = renames.getString(a.id, names.get(i));
            }
        }
    }

    /** An empty name goes back to the automatic one. */
    private void rename(App app, boolean onHome) {
        Tui w = new Tui(this, theme, "Rename " + app.original);
        w.input(app.label, "empty = original", text -> {
            if (text.isEmpty()) renames.edit().remove(app.id).apply();
            else renames.edit().putString(app.id, text).apply();
            name();
            refilter();
            drawPins();
        });
        w.item("[ back ]", () -> appMenu(app, onHome));
        track(w.show());
    }

    private void cache() {
        StringBuilder out = new StringBuilder();
        for (App a : apps) {
            out.append(a.id).append('\t').append(a.installed).append('\t')
                    .append(a.original.replace('\n', ' ')).append('\n');
        }
        getSharedPreferences("cache", MODE_PRIVATE).edit().putString("apps", out.toString()).apply();
    }

    /** Reading every label is slow on old phones, so it happens off the UI thread. */
    private void loadApps() {
        long began = SystemClock.elapsedRealtime();
        new Thread(() -> {
            List<App> found = new ArrayList<>();
            for (UserHandle user : users.getUserProfiles()) {
                for (LauncherActivityInfo info : launcher.getActivityList(null, user)) {
                    ComponentName name = info.getComponentName();
                    if (name.getPackageName().equals(getPackageName())) continue;
                    found.add(new App(info.getLabel().toString(), name, user,
                            info.getFirstInstallTime()));
                }
            }
            runOnUiThread(() -> {
                apps.clear();
                apps.addAll(found);
                cache();
                name();
                Log.i("intuitile", found.size() + " apps read in "
                        + (SystemClock.elapsedRealtime() - began) + " ms");
                if (!prefs.contains("pins")) seedPins();
                pins = new Pins(prefs.getString("pins", ""));
                // forget apps that were uninstalled, so their slots free up
                for (String id : new ArrayList<>(pins.ids())) {
                    if (find(id) == null && !installed(id)) pins.remove(id);
                }
                savePins();
                syncWorkPage();
                refilter();
            });
        }).start();
    }

    /** First run: pin the phone's own dialer, messages, camera and so on. */
    private void seedPins() {
        Intent[] wanted = {
                new Intent(Intent.ACTION_DIAL),
                new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
                new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
                new Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com")),
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC),
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY),
        };
        Pins first = new Pins("");
        for (Intent i : wanted) {
            App app = pick(i);
            if (app != null) first.add(app.id);
        }
        prefs.edit().putString("pins", first.save()).apply();
    }

    /** The default app for an intent, or else the first preinstalled one that handles it. */
    private App pick(Intent i) {
        PackageManager pm = getPackageManager();
        List<ResolveInfo> candidates = new ArrayList<>();
        ResolveInfo preferred = pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
        if (preferred != null) candidates.add(preferred);
        for (ResolveInfo r : pm.queryIntentActivities(i, 0)) {
            if ((r.activityInfo.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0) candidates.add(r);
        }
        for (ResolveInfo r : candidates) {
            for (App a : apps) {
                if (!a.work && a.component.getPackageName().equals(r.activityInfo.packageName)) return a;
            }
        }
        return null;
    }

    private App find(String id) {
        for (App a : apps) if (a.id.equals(id)) return a;
        return null;
    }

    /** True for apps that are only disabled or being updated: keep their pin. */
    private boolean installed(String id) {
        String[] part = id.split("#", 2);
        if (part.length == 2) { // work apps: keep the pin while the profile is paused
            UserHandle user = users.getUserForSerialNumber(Long.parseLong(part[1]));
            return user != null && users.isQuietModeEnabled(user);
        }
        ComponentName name = ComponentName.unflattenFromString(id);
        if (name == null) return false;
        try {
            getPackageManager().getPackageInfo(name.getPackageName(), 0);
            return getPackageManager().getLaunchIntentForPackage(name.getPackageName()) == null;
        } catch (PackageManager.NameNotFoundException gone) {
            return false;
        }
    }

    /** Notification counts changed. */
    private void remark() {
        refilter();
        if (pins != null) drawPins();
        if (tray != null) tray.unread(unread(null).size());
        if (homeNotices != null) {
            boolean any = !unread(null).isEmpty();
            drawHeading(homeNotices, any, any ? "Notifications *" : "No Notifications");
        }
        drawNoticeIcons();
    }

    /** A row of icons that scrolls sideways; hidden until asked for. */
    private HorizontalScrollView iconRow(LinearLayout icons) {
        HorizontalScrollView row = new HorizontalScrollView(this) {
            // while there is more to scroll, sideways is for the icons, not for spaces
            @Override public boolean dispatchTouchEvent(MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN
                        && (canScrollHorizontally(1) || canScrollHorizontally(-1))) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                return super.dispatchTouchEvent(e);
            }
        };
        row.setScrollbarFadingEnabled(false);
        row.addView(icons);
        row.setVisibility(View.GONE);
        return row;
    }

    /** One icon per app with something unread, then the full list; tapping an icon opens the app. */
    private void drawNoticeIcons() {
        List<App> waiting = unread(null);
        for (LinearLayout icons : new LinearLayout[] {noticeIcons, barIcons}) {
            if (icons == null) continue;
            icons.removeAllViews();
            for (App a : waiting) {
                TextView icon = text("", 18, theme.fg);
                Drawable d = appIcons.get(a.id, a.component, a.user, a.label);
                if (d != null) icon.setCompoundDrawables(d, null, null, null);
                else icon.setText(a.label.isEmpty() ? "?"
                        : a.label.substring(0, 1).toUpperCase(Locale.getDefault()));
                icon.setGravity(Gravity.CENTER);
                icon.setPadding(dp(10), dp(6), dp(10), dp(6));
                icon.setBackground(theme.pressable());
                icon.setContentDescription("Open " + a.label);
                icon.setOnClickListener(v -> launch(a));
                icons.addView(icon);
            }
        }
        // nothing left: the rows close
        if (waiting.isEmpty()) {
            if (noticeRow != null) noticeRow.setVisibility(View.GONE);
            if (barRow != null) barRow.setVisibility(View.GONE);
        }
    }

    private void refilter() {
        for (Drawer d : drawers()) filter(d);
    }

    /** Every app list: the two pages and any placed as widgets. */
    private List<Drawer> drawers() {
        List<Drawer> all = new ArrayList<>();
        all.add(personal);
        all.add(work);
        all.addAll(tiles);
        if (up != null) all.add(up);
        return all;
    }

    /** A gap with the widget background behind it, as other widgets have. */
    static boolean isFill(String widget) {
        return widget.startsWith("fill:");
    }

    /** Empty widgets of a set height: plain gaps and filled ones. */
    static boolean isGap(String widget) {
        return widget.startsWith("gap:") || isFill(widget);
    }

    static boolean isList(String widget) {
        return widget.equals("apps tiled") || widget.equals("work tiled");
    }

    /** App lists and terminals: they take the room there is and scroll inside. */
    static boolean fills(String widget) {
        return isList(widget) || TerminalWidget.is(widget);
    }

    /** Whether a space holds a widget that fills it. */
    private static boolean hasList(Layout.Space space) {
        for (String w : space.widgets) if (fills(w)) return true;
        return false;
    }

    private Drawer listIn(Layout.Space space) {
        for (Drawer d : tiles) if (space.widgets.contains(d.widget)) return d;
        return null;
    }

    /**
     * The notification section first (when open), then search results in the
     * chosen order; by name, under letter headings that can be closed.
     */
    private void filter(Drawer d) {
        if (d.adapter == null) return;
        String q = d.search.getText().toString().trim().toLowerCase(Locale.getDefault());
        List<App> found = new ArrayList<>();
        for (App a : apps) {
            // a renamed app is still found by its own name
            String names = (a.label + "\n" + a.original).toLowerCase(Locale.getDefault());
            if (a.work == d.work && (q.isEmpty() || names.contains(q))) found.add(a);
        }
        Collections.sort(found, sort.order());

        List<App> waiting = unread(d.work);
        boolean open = prefs.getBoolean("open:notifications", false);
        drawHeading(d.notices, !waiting.isEmpty(), (open ? "\u25be " : "\u25b8 ") + "Notifications"
                + (waiting.isEmpty() ? "" : " [" + waiting.size() + "] *"));
        boolean allFolded = prefs.getBoolean("allFolded", false);
        d.fold.setText(Format.glyph(allFolded ? 984399 : 984398));
        d.fold.setContentDescription(allFolded ? "Open all groups" : "Close all groups");
        d.shown.clear();
        if (open && q.isEmpty()) {
            if (waiting.isEmpty()) d.shown.add(new Row(null, "no new notifications", null));
            for (App a : waiting) d.shown.add(new Row(a, null, null));
        }
        // the pinned apps, as on the home screen, at hand at the top of the list; not known yet
        // while the screen is first built (the list is filled again once the apps are in)
        if (q.isEmpty() && pins != null) {
            List<App> pinnedApps = new ArrayList<>();
            for (String id : pins.ids()) {
                App a = find(id);
                if (a != null && a.work == d.work) pinnedApps.add(a);
            }
            if (!pinnedApps.isEmpty()) {
                boolean show = prefs.getBoolean("open:pinned", true);
                d.shown.add(new Row(null, (show ? "\u25be " : "\u25b8 ") + "Pinned", "pinned"));
                if (show) for (App a : pinnedApps) d.shown.add(new Row(a, null, null));
            }
        }

        boolean searching = !q.isEmpty();
        boolean letters = !searching && (sort == Sort.NAME_AZ || sort == Sort.NAME_ZA);
        // in the other orders there are no letters, so one heading folds the lot
        boolean visible = true;
        if (!searching && !letters && allFolded) {
            visible = !closed("all");
            d.shown.add(new Row(null, (visible ? "\u25be " : "\u25b8 ") + "Apps", "all"));
        }
        // listed above already: do not show them a second time
        if (open && q.isEmpty()) found.removeAll(waiting);
        String current = null;
        for (App a : found) {
            if (letters) {
                String letter = Names.letter(a.label);
                if (!letter.equals(current)) {
                    current = letter;
                    visible = !closed("letter " + letter);
                    d.shown.add(new Row(null, (visible ? "\u25be " : "\u25b8 ") + letter,
                            "letter " + letter));
                }
            }
            if (visible) d.shown.add(new Row(a, null, null));
        }
        d.adapter.notifyDataSetChanged();
    }

    /** A group is closed if all were folded, unless it was toggled since (or the reverse). */
    private boolean closed(String section) {
        return prefs.getBoolean("allFolded", false) ^ prefs.getBoolean("flip:" + section, false);
    }

    private void toggle(String section) {
        if (section.equals("pinned")) { // open unless closed
            prefs.edit().putBoolean("open:pinned", !prefs.getBoolean("open:pinned", true)).apply();
            refilter();
            return;
        }
        String key = section.equals("notifications") ? "open:notifications" : "flip:" + section;
        prefs.edit().putBoolean(key, !prefs.getBoolean(key, false)).apply();
        refilter();
        if (section.equals("notifications")) {
            for (Drawer d : drawers()) if (d.list != null) d.list.setSelection(0);
        }
    }

    /** Closes or opens every group at once; remembered across restarts. */
    private void foldAll(boolean folded) {
        SharedPreferences.Editor edit = prefs.edit();
        for (String key : prefs.getAll().keySet()) {
            if (key.startsWith("flip:") || key.startsWith("closed:")) edit.remove(key);
        }
        edit.putBoolean("allFolded", folded);
        if (folded) edit.putBoolean("open:notifications", false);
        edit.apply();
        refilter();
    }

    /** Apps with unread notifications, by name; null for both profiles. */
    private List<App> unread(Boolean ofWork) {
        List<App> waiting = new ArrayList<>();
        for (App a : apps) {
            if ((ofWork == null || a.work == ofWork) && a.unread() > 0) waiting.add(a);
        }
        Collections.sort(waiting, Sort.NAME_AZ.order());
        return waiting;
    }

    /** Bold: highlighted with a red star while something is unread, dim otherwise. */
    private void drawHeading(TextView v, boolean unread, String text) {
        SpannableString s = new SpannableString(text);
        if (unread) {
            int red = Palette.light(theme.bg) ? 0xffc62828 : 0xffff5f5f;
            s.setSpan(new ForegroundColorSpan(red), s.length() - 1, s.length(), 0);
        }
        v.setTypeface(theme.mono, Typeface.BOLD);
        v.setTextColor(unread ? theme.accent : theme.dim);
        v.setText(s);
    }

    /** The home screen's list of apps with unread notifications. */
    /** The list of every notification's app; from the notifications widget's settings. */
    void showNotices() {
        Tui w = new Tui(this, theme, "Notifications");
        if (!MediaBar.allowed(this)) {
            w.note("Notification access is off.");
            w.item("grant access >", () -> startActivity(
                    new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        } else {
            List<App> waiting = unread(null);
            if (waiting.isEmpty()) w.note("no new notifications");
            for (App a : waiting) {
                int n = a.unread();
                w.exact(a.label + (a.work ? " (work)" : "") + " [" + n + "]", () -> launch(a));
            }
            if (!waiting.isEmpty()) {
                w.item("mark all as read", () -> MediaAccess.clearAll(this));
            }
        }
        w.item("[ back ]", () -> {});
        track(w.show());
    }

    private void chooseSort() {
        hideKeyboard();
        Tui menu = new Tui(this, theme, "Sort by");
        for (Sort s : Sort.values()) {
            menu.item((s == sort ? "(*) " : "( ) ") + s.title, () -> {
                sort = s;
                prefs.edit().putString("sort", sort.name()).apply();
                for (Drawer d : drawers()) {
                    if (d.sortButton == null) continue;
                    d.sortButton.setText(sort.tag + " \u2195");
                    d.list.setSelection(0);
                }
                refilter();
            });
        }
        track(menu.show());
    }

    /** The long-press menu of an app, on the home screen or in the list. */
    private void appMenu(App app, boolean onHome) {
        appMenu(app, onHome, null);
    }

    private void appMenu(App app, boolean onHome, Drawer from) {
        if (pins == null) return;
        hideKeyboard();
        Tui menu = new Tui(this, theme, app.label);
        // an app list widget fills its space: its own panel is reached from here
        if (from != null && from.widget != null && from.page.getParent() instanceof HoldBox) {
            HoldBox box = (HoldBox) from.page.getParent();
            menu.item("[=] this widget >", () -> widgetMenu(box, from.widget));
        }
        if (onHome && pins.ids().size() > 1) menu.item("[^] reorder pinned", this::arrangePins);
        if (onHome && pinned != null && pinned.getParent().getParent() instanceof HoldBox) {
            HoldBox box = (HoldBox) pinned.getParent().getParent();
            menu.item("[=] this widget >", () -> widgetMenu(box, "pinned"));
        }
        menu.item(pins.has(app.id) ? "[-] unpin" : "[+] pin to home", () -> togglePin(app));
        menu.item("[r] rename", () -> rename(app, onHome));
        menu.item("[i] app info", () -> appInfo(app));
        // only Android may stop another app: its app page has the button
        menu.item("[!] force stop >", () -> {
            Toast.makeText(this, "Tap Force stop on this page", Toast.LENGTH_LONG).show();
            appInfo(app);
        });
        if (removable(app)) menu.item("[!] uninstall", () -> uninstall(app));
        else menu.item("[!] disable >", () -> {
            Toast.makeText(this, "Preinstalled: it can only be disabled", Toast.LENGTH_LONG).show();
            appInfo(app);
        });
        menu.item("[ back ]", () -> {});
        track(menu.show());
    }

    /** Move pinned apps up and down as often as needed; home follows along. */
    private void arrangePins() {
        Tui w = new Tui(this, theme, "Pinned apps");
        w.arrange(new Tui.Order() {
            @Override public List<String> keys() { return new ArrayList<>(pins.ids()); }
            @Override public String name(String key) {
                App app = find(key);
                return app == null ? "(unavailable)" : app.label;
            }
            @Override public void move(String key, int by) {
                pins.move(key, by);
                savePins();
            }
        });
        w.item("[ back ]", () -> {});
        track(w.show());
    }

    /** Preinstalled apps cannot be uninstalled (app info can disable them). */
    private boolean removable(App app) {
        try {
            LauncherActivityInfo info = launcher.resolveActivity(
                    new Intent().setComponent(app.component), app.user);
            return info != null
                    && (info.getApplicationInfo().flags & ApplicationInfo.FLAG_SYSTEM) == 0;
        } catch (SecurityException e) {
            return false;
        }
    }

    /** Android shows its own confirmation before removing anything. */
    private void uninstall(App app) {
        Intent i = new Intent(Intent.ACTION_DELETE,
                Uri.fromParts("package", app.component.getPackageName(), null))
                .putExtra(Intent.EXTRA_USER, app.user);
        try {
            startActivity(i);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, "Cannot uninstall: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void appInfo(App app) {
        try {
            launcher.startAppDetailsActivity(app.component, app.user, null, null);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, "Cannot open app info: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void drawPins() {
        if (pinned == null) return; // no space holds the pinned apps
        pinned.removeAllViews();
        // every pin, then a "+" while there is still room in the box
        int count = pins.ids().size() < theme.prefs.getInt("pinnedRows", 6)
                ? pins.ids().size() + 1 : pins.ids().size();
        for (int i = 0; i < count; i++) {
            App app = i < pins.ids().size() ? find(pins.ids().get(i)) : null;
            TextView row = row();
            row.setBackground(theme.pressable());
            if (app == null) {
                row.setText("+");
                row.setTextColor(theme.line);
                row.setOnClickListener(v -> {
                    if (layout.has(Layout.APPS) && personal.page != null) {
                        pager.show(pager.indexOfChild(personal.page), true);
                    } else {
                        findApp(false);
                    }
                });
            } else {
                row.setText(marked(app));
                icon(row, app);
                row.setOnClickListener(v -> launch(app));
                row.setOnLongClickListener(v -> {
                    appMenu(app, true);
                    return true;
                });
            }
            row.setTextSize(18 * factor("pinned"));
            row.setMinHeight(0);
            pinned.addView(row, new LinearLayout.LayoutParams(-1, Math.round(dp(48) * factor("pinned"))));
        }
    }

    private void togglePin(App app) {
        if (pins == null) return;
        String message;
        if (pins.has(app.id)) {
            pins.remove(app.id);
            message = "Unpinned " + app.label;
        } else {
            pins.add(app.id);
            message = "Pinned " + app.label;
        }
        savePins();
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private void savePins() {
        prefs.edit().putString("pins", pins.save()).apply();
        drawPins();
    }

    /** The largest text size up to "full" at which the field's hint fits its width. */
    private void fitHint(EditText field, float full) {
        field.setTag(full);
        int room = field.getWidth() - field.getTotalPaddingLeft() - field.getTotalPaddingRight();
        if (room <= 0 || field.getHint() == null) return;
        android.text.TextPaint paint = new android.text.TextPaint(field.getPaint());
        float size = full, least = Math.min(full, dp(12));
        paint.setTextSize(size);
        while (size > least && android.text.Layout.getDesiredWidth(field.getHint(), paint) > room) {
            size -= 1;
            paint.setTextSize(size);
        }
        if (Math.abs(size - field.getTextSize()) < 0.5f) return;
        float chosen = size;
        field.post(() -> field.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, chosen));
    }

    private boolean hasWorkApps() {
        for (App a : apps) if (a.work) return true;
        return false;
    }

    private void drawProfile(Drawer d) {
        d.profile.setText(Format.glyph(d.work ? 0xF0F2 : 0xF007));
        d.profile.setContentDescription(d.work ? "Work apps: tap for personal" : "Personal apps: tap for work");
        d.search.setHint(theme.searchHint(d.work ? "Work" : "All Apps"));
        fitHint(d.search, d.search.getTag() instanceof Float ? (Float) d.search.getTag() : d.search.getTextSize());
    }

    /** The app list over the space, as a swipe up opens it. */
    private void openUp() {
        if (upLayer != null) return;
        up = new Drawer(false);
        up.switchable = true;
        View page = drawerPage(up);
        if (!tiled()) page.setPadding(0, 0, 0, 0); // the layer keeps it clear of the status bar
        FrameLayout layer = new FrameLayout(this);
        // the wallpaper shows through: the window's own background is the wallpaper
        layer.setBackgroundColor(tiled() ? 0 : theme.scrim());
        layer.setClickable(true); // nothing under it reacts
        ViewGroup content = findViewById(android.R.id.content);
        // the bar stays in sight above the list, as on the spaces
        int below = 0;
        for (View on : new View[] {tray, barRow}) {
            if (on == null || on.getVisibility() != View.VISIBLE || on.getHeight() == 0) continue;
            int[] at = new int[2], base = new int[2];
            on.getLocationOnScreen(at);
            content.getLocationOnScreen(base);
            below = Math.max(below, at[1] - base[1] + on.getHeight());
        }
        int under = below;
        layer.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(0, under > 0 ? 0 : insets.getSystemWindowInsetTop(), 0, insets.getSystemWindowInsetBottom());
            return insets;
        });
        layer.addView(page, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(-1, -1);
        place.topMargin = under;
        content.addView(layer, place);
        layer.requestApplyInsets();
        upLayer = layer;
        pager.setVisibility(View.INVISIBLE); // the wallpaper behind the list, not the space
        filter(up);
        if (theme.animations) {
            layer.setTranslationY(getResources().getDisplayMetrics().heightPixels / 3f);
            layer.setAlpha(0f);
            layer.animate().translationY(0).alpha(1f).setDuration(180).start();
        }
        if (theme.prefs.getBoolean("drawerKeyboard", true)) {
            EditText field = up.search;
            field.post(() -> {
                field.requestFocus();
                ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                        .showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
            });
        }
    }

    /** Closes the swipe up list; false if it was not open. */
    private boolean closeUp() {
        if (upLayer == null) return false;
        hideKeyboard();
        FrameLayout layer = upLayer;
        upLayer = null;
        up = null;
        pager.setVisibility(View.VISIBLE);
        Runnable gone = () -> {
            if (layer.getParent() != null) ((ViewGroup) layer.getParent()).removeView(layer);
        };
        if (theme.animations) {
            layer.animate().translationY(layer.getHeight() / 3f).alpha(0f).setDuration(150).withEndAction(gone).start();
        } else {
            gone.run();
        }
        return true;
    }

    // a vertical swipe: up over a blank space opens the app list, down on that list closes it
    private float downX, downY;
    private boolean mayOpen, swallow;

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            swallow = false;
            downX = e.getRawX();
            downY = e.getRawY();
            mayOpen = upLayer != null
                    ? !blocks(upLayer, downX, downY, -1)
                    : theme != null && theme.prefs.getBoolean("swipeApps", false) && pager != null
                            && space(pager.page()).kind.equals(Layout.BLANK)
                            && !blocks(getWindow().getDecorView(), downX, downY, 1);
        } else if (action == MotionEvent.ACTION_MOVE && mayOpen && !swallow) {
            float dy = e.getRawY() - downY, dx = e.getRawX() - downX;
            boolean opening = upLayer == null;
            if ((opening ? -dy : dy) > dp(72) && Math.abs(dy) > 2 * Math.abs(dx)) {
                swallow = true;
                // what was under the finger lets go, as when a parent takes a gesture
                MotionEvent cancel = MotionEvent.obtain(e);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                if (opening) openUp();
                else closeUp();
                return true;
            }
        }
        if (swallow) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) swallow = false;
            return true;
        }
        return super.dispatchTouchEvent(e);
    }

    /** Whether something under the point uses vertical drags itself, or can still scroll that way. */
    private boolean blocks(View v, float x, float y, int direction) {
        if (v.getVisibility() != View.VISIBLE) return false;
        int[] at = new int[2];
        v.getLocationOnScreen(at);
        if (x < at[0] || y < at[1] || x >= at[0] + v.getWidth() || y >= at[1] + v.getHeight()) return false;
        if (v instanceof TermView || v instanceof Tray || v instanceof SketchView || v instanceof Sliders
                || v instanceof SeekBar || v instanceof android.appwidget.AppWidgetHostView) return true;
        if (v.canScrollVertically(direction)) return true;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = g.getChildCount() - 1; i >= 0; i--) {
                if (blocks(g.getChildAt(i), x, y, direction)) return true;
            }
        }
        return false;
    }

    private void launch(App app) {
        closeUp();
        hideKeyboard();
        try {
            launcher.startMainActivity(app.component, app.user, null, null);
            MediaAccess.opened(this, app.sender());
            counts.edit().putInt(app.id, app.launches() + 1).apply();
            opened.edit().putLong(app.id, System.currentTimeMillis()).apply();
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, "Cannot open " + app.label + ": " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void resetDrawers() {
        hideKeyboard();
        if (web != null) {
            web.setText("");
            web.clearFocus();
        }
        for (Drawer d : drawers()) {
            if (d.search == null) continue;
            d.search.setText(""); // also re-sorts, so "most used" is current
            d.search.clearFocus();
            d.list.setSelection(0);
        }
    }

    /** Ready to type as soon as a page with a text field is on screen. */
    void openKeyboard(EditText field) {
        field.post(() -> {
            // the swipe may already have gone back by now
            Layout.Space on = space(pager.page());
            if (on.kind.equals(Layout.BLANK) && listIn(on) == null) return;
            field.requestFocus();
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                    .showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
        });
    }

    void hideKeyboard() {
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(pager.getWindowToken(), 0);
    }

    private void drawDots(int page) {
        String kind = space(page).kind;
        // a tiled app list has wallpaper around it, as a blank space does
        boolean plain = kind.equals(Layout.BLANK) || tiled();
        dots.setBackgroundColor(plain ? 0 : theme.scrim());
        if (tray != null && !theme.prefs.getBoolean("barLine", true)) {
            tray.setBackgroundColor(plain ? 0 : theme.scrim());
        }
        below.setBackgroundColor(plain ? 0 : theme.scrim());
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < pager.getChildCount(); i++) {
            if (i > 0) s.append("  ");
            s.append(i == page ? "\u25cf" : "\u25cb");
        }
        dots.setText(s);
    }

    LinearLayout column() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        // keeps the search field from grabbing focus (and the keyboard) on start
        v.setFocusableInTouchMode(true);
        // or a Back or arrow key leaves a grey wash over the whole screen
        if (Build.VERSION.SDK_INT >= 26) v.setDefaultFocusHighlightEnabled(false);
        return v;
    }

    TextView text(String s, int sp, int color) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setTypeface(theme.mono);
        theme.style(v);
        return v;
    }

    TextView row() {
        TextView v = text("", 18, theme.fg);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(dp(24), 0, dp(24), 0);
        v.setMinHeight(dp(48));
        return v;
    }

    private TextClock clock(String h24, String h12, int sp, int color) {
        TextClock v = new TextClock(this);
        v.setFormat24Hour(h24);
        v.setFormat12Hour(h12);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setTypeface(theme.mono);
        theme.style(v);
        v.setGravity(Gravity.CENTER);
        return v;
    }

    int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
