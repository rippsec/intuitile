package dev.intuitile.launcher;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** The time in the cities of the user's choosing, one row each. Works offline. */
final class WorldClock {
    private WorldClock() {}

    /** The chosen time zone ids, such as "Europe/Paris", in order. */
    static List<String> zones(Theme theme) {
        List<String> zones = new ArrayList<>();
        for (String zone : theme.prefs.getString("zones", "").split("\n")) {
            if (!zone.isEmpty() && !zones.contains(zone)) zones.add(zone);
        }
        return zones;
    }

    static View build(Main activity, Theme theme) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(theme.widgetBox());
        box.setPadding(activity.dp(16), activity.dp(8), activity.dp(16), activity.dp(8));
        List<String> zones = zones(theme);
        if (zones.isEmpty()) {
            TextView hint = activity.text("add a city", 15, theme.dim);
            hint.setGravity(Gravity.CENTER);
            hint.setMinHeight(activity.dp(40));
            box.addView(hint);
        }
        for (String zone : zones) {
            LinearLayout row = new LinearLayout(activity);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView city = activity.text(Format.city(zone), 15, theme.dim);
            city.setSingleLine(true);
            row.addView(city, new LinearLayout.LayoutParams(0, -2, 1));
            // the weekday shows when it is already tomorrow, or still yesterday, there
            TextClock time = new TextClock(activity);
            time.setTimeZone(zone);
            time.setFormat24Hour("EEE HH:mm");
            time.setFormat12Hour("EEE h:mm a");
            time.setTypeface(theme.mono);
            time.setTextSize(18);
            time.setTextColor(theme.fg);
            theme.style(time);
            row.addView(time);
            box.addView(row, new LinearLayout.LayoutParams(-1, activity.dp(32)));
        }
        box.setContentDescription("World clock");
        box.setOnClickListener(v -> new SettingsMenu(activity).show("widget:world clock"));
        return box;
    }
}
