package dev.intuitile.launcher;

import android.app.Activity;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.UserHandle;
import android.os.UserManager;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Other apps' home screen widgets. Layout names: "android:ID" for a placed one,
 * "pending:component" for one that came from a backup and is not yet set up.
 */
final class Widgets {
    static final int BIND = 11, CONFIGURE = 12;

    private final Activity activity;
    private final Theme theme;
    private final AppWidgetManager manager;
    private final AppWidgetHost host;
    /** What is being added survives the activity being rebuilt meanwhile. */
    private final SharedPreferences adding;

    Widgets(Activity activity, Theme theme) {
        this.activity = activity;
        this.theme = theme;
        manager = AppWidgetManager.getInstance(activity);
        host = new AppWidgetHost(activity.getApplicationContext(), 1);
        adding = activity.getSharedPreferences("adding", Activity.MODE_PRIVATE);
    }

    void start() {
        host.startListening();
    }

    void stop() {
        host.stopListening();
    }

    /** Gives back the ids of widgets that no space holds any more. */
    void cleanUp(Layout layout) {
        if (Build.VERSION.SDK_INT < 26) return;
        for (int id : host.getAppWidgetIds()) {
            if (id != adding.getInt("id", -1) && layout.where("android:" + id) == null) {
                host.deleteAppWidgetId(id);
            }
        }
    }

    /** A name for menus. */
    String label(String widget) {
        AppWidgetProviderInfo info = null;
        if (widget.startsWith("android:")) {
            info = manager.getAppWidgetInfo(Integer.parseInt(widget.substring(8)));
        } else if (widget.startsWith("pending:")) {
            info = find(widget.substring(8));
        } else {
            return widget.startsWith("gap:") ? "gap" : widget.startsWith("fill:") ? "filled gap" : TerminalWidget.is(widget) ? "terminal" : widget;
        }
        return info == null ? "missing widget" : info.loadLabel(activity.getPackageManager());
    }

    int height(int id) {
        AppWidgetProviderInfo info = manager.getAppWidgetInfo(id);
        int natural = info == null ? theme.dp(110) : Math.max(info.minHeight, theme.dp(110));
        return theme.prefs.getInt("height:" + id, natural);
    }

    void resize(int id, int by) {
        theme.prefs.edit().putInt("height:" + id,
                Math.max(theme.dp(60), Math.min(theme.dp(560), height(id) + theme.dp(by)))).apply();
    }

    /** The widget itself, or null if its app is gone. */
    AppWidgetHostView view(int id) {
        AppWidgetProviderInfo info = manager.getAppWidgetInfo(id);
        if (info == null) return null;
        AppWidgetHostView view = host.createView(activity.getApplicationContext(), id, info);
        view.setAppWidget(id, info);
        int width = (int) (activity.getResources().getDisplayMetrics().widthPixels
                / activity.getResources().getDisplayMetrics().density) - 64;
        int tall = (int) (height(id) / activity.getResources().getDisplayMetrics().density);
        view.updateAppWidgetSize(new Bundle(), width, tall, width, tall);
        return view;
    }

    private List<AppWidgetProviderInfo> providers() {
        List<AppWidgetProviderInfo> all = new ArrayList<>();
        UserManager users = (UserManager) activity.getSystemService(Activity.USER_SERVICE);
        for (UserHandle user : users.getUserProfiles()) {
            all.addAll(manager.getInstalledProvidersForProfile(user));
        }
        return all;
    }

    private AppWidgetProviderInfo find(String component) {
        for (AppWidgetProviderInfo p : providers()) {
            if (p.provider.flattenToString().equals(component)) return p;
        }
        return null;
    }

    /** Menu: first the app, then one of its widgets. */
    void choose(String space) {
        Map<String, List<AppWidgetProviderInfo>> apps = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (AppWidgetProviderInfo p : providers()) {
            String name = appName(p);
            if (!p.getProfile().equals(android.os.Process.myUserHandle())) name += " (work)";
            if (!apps.containsKey(name)) apps.put(name, new ArrayList<>());
            apps.get(name).add(p);
        }
        Tui w = new Tui(activity, theme, "Android widgets").limit(8);
        if (apps.isEmpty()) w.note("No app offers a widget.");
        for (Map.Entry<String, List<AppWidgetProviderInfo>> app : apps.entrySet()) {
            w.exact(app.getKey() + " >", () -> {
                Tui list = new Tui(activity, theme, app.getKey()).limit(8);
                for (AppWidgetProviderInfo p : app.getValue()) {
                    list.exact(p.loadLabel(activity.getPackageManager()), () -> add(p, space, null));
                }
                list.item("< back", () -> choose(space));
                list.show();
            });
        }
        w.item("< back", () -> new SettingsMenu((Main) activity).show("widgets:" + space));
        w.show();
    }

    /** The app's name, looked up in the profile the widget belongs to. */
    private String appName(AppWidgetProviderInfo p) {
        String app = p.provider.getPackageName();
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                LauncherApps apps = (LauncherApps) activity.getSystemService(Activity.LAUNCHER_APPS_SERVICE);
                return apps.getApplicationInfo(app, 0, p.getProfile())
                        .loadLabel(activity.getPackageManager()).toString();
            }
            return activity.getPackageManager().getApplicationLabel(
                    activity.getPackageManager().getApplicationInfo(app, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return app;
        }
    }

    /** Sets up a widget that came from a backup. */
    void restore(String widget, String space) {
        AppWidgetProviderInfo info = find(widget.substring(8));
        if (info == null) toast("Install the app that provides this widget first");
        else add(info, space, widget);
    }

    private void add(AppWidgetProviderInfo info, String space, String replaces) {
        int id = host.allocateAppWidgetId();
        adding.edit().clear().putInt("id", id).putString("space", space)
                .putString("replaces", replaces).apply();
        if (manager.bindAppWidgetIdIfAllowed(id, info.getProfile(), info.provider, null)) {
            configure(id);
            return;
        }
        // Android asks the user to allow it
        Intent ask = new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.getProfile());
        try {
            ((Main) activity).stayHere();
            activity.startActivityForResult(ask, BIND);
        } catch (ActivityNotFoundException e) {
            abandon("This phone cannot add widgets to other launchers");
        }
    }

    private void configure(int id) {
        AppWidgetProviderInfo info = manager.getAppWidgetInfo(id);
        if (info != null && info.configure != null) {
            try {
                ((Main) activity).stayHere();
                host.startAppWidgetConfigureActivityForResult(activity, id, 0, CONFIGURE, null);
                return;
            } catch (ActivityNotFoundException | SecurityException e) {
                toast("Its settings screen cannot be opened; added as it is");
            }
        }
        place(id);
    }

    /** The answers of the two system screens; true if the request was one of ours. */
    boolean result(int request, int result) {
        if (request != BIND && request != CONFIGURE) return false;
        int id = adding.getInt("id", -1);
        if (id == -1) return true;
        if (result != Activity.RESULT_OK) abandon("Widget not added");
        else if (request == BIND) configure(id);
        else place(id);
        return true;
    }

    private void abandon(String why) {
        host.deleteAppWidgetId(adding.getInt("id", -1));
        adding.edit().clear().apply();
        toast(why);
    }

    private void place(int id) {
        String space = adding.getString("space", ""), replaces = adding.getString("replaces", null);
        Layout layout = Main.layout(theme);
        if (replaces != null && layout.where(replaces) != null) layout.replace(replaces, "android:" + id);
        else layout.put("android:" + id, space);
        theme.prefs.edit().putString("layout", layout.text()).apply();
        adding.edit().clear().apply();
        ((Main) activity).rebuild(null, space);
    }

    private void toast(String message) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
    }
}
