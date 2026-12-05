package dev.intuitile.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.BatteryManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The bar: modules chosen and ordered by the user, like polybar. The first sits
 * on the left, the others on the right. Weather and lamp are the status row's.
 */
final class Tray extends LinearLayout {
    static final String[] MODULES =
            {"time", "notifications", "ringer", "network", "weather", "lamp", "battery"};

    private final Theme theme;
    private TextView ringer, network, batteryIcon, percent, star;
    /** The weather and the lamp, which have their own work to do; may be absent. */
    final List<StatusRow> rows = new ArrayList<>();
    StatusRow weather;
    private int battery = -1;
    private boolean plugged, listening;
    private int unread;
    /** Tapping the star: shows which apps have something unread. */
    Runnable onStar;
    private final boolean text;

    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_BATTERY_CHANGED.equals(i.getAction())) read(i);
            draw();
        }
    };

    /** All modules in the saved order; those switched off are included. */
    static List<String> order(Theme theme) {
        return Pins.order(theme.prefs.getString("barOrder", ""), MODULES).ids();
    }

    static boolean on(Theme theme, String module) {
        return theme.prefs.getBoolean("bar:" + module, true);
    }

    Tray(Context c, Theme theme) {
        super(c);
        this.theme = theme;
        text = theme.prefs.getBoolean("barText", false);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(theme.dp(12), 0, theme.dp(12), 0);
        boolean first = true;
        for (String module : order(theme)) {
            if (!on(theme, module)) continue;
            View v = module(c, module);
            if (v == null) continue;
            addView(v);
            if (first) addView(new View(c), new LayoutParams(0, 1, 1)); // left | right
            first = false;
        }
        if (first) addView(new View(c), new LayoutParams(0, 1, 1));
    }

    private View module(Context c, String module) {
        switch (module) {
            case "time":
                TextClock time = new TextClock(c);
                time.setFormat24Hour("HH:mm");
                time.setFormat12Hour("h:mm");
                return pad(style(time));
            case "notifications":
                star = style(new TextView(c));
                star.setTextColor(Palette.light(theme.bg) ? 0xffc62828 : 0xffff5f5f);
                star.setTextSize(20);
                star.setMinWidth(theme.dp(32));
                star.setGravity(Gravity.CENTER);
                star.setContentDescription("Show apps with notifications");
                star.setOnClickListener(v -> { if (onStar != null) onStar.run(); });
                return star;
            case "ringer":
                return ringer = icon(c);
            case "network":
                return network = icon(c);
            case "battery":
                LinearLayout box = new LinearLayout(c);
                box.setGravity(Gravity.CENTER_VERTICAL);
                box.addView(batteryIcon = icon(c));
                box.addView(percent = style(new TextView(c)));
                percent.setVisibility(text ? VISIBLE : GONE);
                return box;
            case "weather":
            case "lamp":
                if (module.equals("lamp") && !Lamp.available(c)) return null;
                StatusRow row = new StatusRow(c, theme, Collections.singletonList(module), !text);
                rows.add(row);
                if (module.equals("weather")) weather = row;
                return row;
            default:
                return null;
        }
    }

    void start() {
        IntentFilter f = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        f.addAction(ConnectivityManager.CONNECTIVITY_ACTION);
        f.addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED);
        f.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
        // the battery state is sticky: it is handed back right away
        Intent now = getContext().registerReceiver(changes, f);
        listening = true;
        if (now != null && Intent.ACTION_BATTERY_CHANGED.equals(now.getAction())) read(now);
        draw();
        for (StatusRow r : rows) r.start();
    }

    void stop() {
        if (listening) getContext().unregisterReceiver(changes);
        listening = false;
        for (StatusRow r : rows) r.stop();
    }

    void unread(int apps) {
        unread = apps;
        draw();
    }

    private void read(Intent i) {
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        battery = level < 0 || scale <= 0 ? -1 : level * 100 / scale;
        plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
    }

    private void draw() {
        Context c = getContext();
        if (star != null) {
            star.setText(unread > 0 ? "*" : "");
            star.setVisibility(unread > 0 ? VISIBLE : GONE);
        }
        if (ringer != null) {
            int mode = ((AudioManager) c.getSystemService(Context.AUDIO_SERVICE)).getRingerMode();
            ringer.setText(mode == AudioManager.RINGER_MODE_SILENT ? Format.glyph(984449)
                    : mode == AudioManager.RINGER_MODE_VIBRATE ? Format.glyph(984422) : "");
            ringer.setVisibility(mode == AudioManager.RINGER_MODE_NORMAL ? GONE : VISIBLE);
        }
        if (network != null) {
            NetworkInfo net = ((ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE))
                    .getActiveNetworkInfo();
            boolean plane = Settings.Global.getInt(c.getContentResolver(),
                    Settings.Global.AIRPLANE_MODE_ON, 0) != 0;
            network.setText(Format.glyph(plane ? 983069 : net == null || !net.isConnected() ? 984490
                    : net.getType() == ConnectivityManager.TYPE_WIFI ? 984489 : 984226));
        }
        if (batteryIcon != null) {
            batteryIcon.setText(battery < 0 ? "" : Format.batteryIcon(battery, plugged));
            percent.setText(battery < 0 ? "" : battery + "%");
        }
    }

    private TextView icon(Context c) {
        TextView v = style(new TextView(c));
        v.setTypeface(theme.icons);
        v.setTextSize(17);
        // glyphs are drawn wider than they say: a wide box and no padding, or they are cut
        v.setMinWidth(theme.dp(32));
        v.setPadding(0, 0, 0, 0);
        v.setGravity(Gravity.CENTER);
        return v;
    }

    private View pad(View v) {
        v.setPadding(theme.dp(5), 0, theme.dp(5), 0);
        return v;
    }

    private <T extends TextView> T style(T v) {
        v.setTypeface(theme.mono);
        v.setTextSize(14);
        v.setTextColor(theme.fg);
        v.setGravity(Gravity.CENTER_VERTICAL);
        theme.style(v);
        return v;
    }
}
