package dev.intuitile.launcher;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Battery and current weather on one line. The place is the phone's approximate
 * location, or a city typed by the user. Weather comes from open-meteo.com and is
 * fetched only when the launcher is shown and the last reading is older than MAX_AGE.
 */
final class StatusRow extends LinearLayout {
    private static final long MAX_AGE = 30 * 60 * 1000;
    private static final long TOO_OLD = 3 * 60 * 60 * 1000;
    private static final long LOCATE_TIMEOUT = 20 * 1000;
    static final int LOCATION_REQUEST = 1;
    private static final String LOCATION = Manifest.permission.ACCESS_COARSE_LOCATION;

    private final SharedPreferences prefs;
    private final TextView batteryIcon, battery, weatherIcon, weather;
    private boolean listening, fetching;
    /** Why the location could not be read, or null. */
    private String problem;
    private LocationListener waiting;
    private Runnable timeout;

    private final BroadcastReceiver power = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { drawBattery(i); }
    };

    private final Theme theme;
    private final boolean showBattery, showWeather;
    static final String[] INDICATORS = {"battery", "weather", "lamp"};
    private Lamp lamp;

    StatusRow(Context c, Theme theme, java.util.List<String> show) {
        super(c);
        this.theme = theme;
        showBattery = show.contains("battery");
        showWeather = show.contains("weather");
        Typeface font = theme.mono;
        int color = theme.fg;
        setGravity(Gravity.CENTER);
        prefs = c.getSharedPreferences("weather", Context.MODE_PRIVATE);
        Typeface icons = theme.icons;
        batteryIcon = label(icons, color);
        battery = label(font, color);
        weatherIcon = label(icons, color);
        weather = label(font, color);
        batteryIcon.setTextSize(18);
        weatherIcon.setTextSize(18);
        // Icon glyphs are drawn wider than their advance, and a TextView clips at its
        // padding: use a wider box with no padding instead.
        int box = Math.round(32 * getResources().getDisplayMetrics().density);
        batteryIcon.setPadding(0, 0, 0, 0);
        weatherIcon.setPadding(0, 0, 0, 0);
        batteryIcon.setMinWidth(box);
        weatherIcon.setMinWidth(box);
        battery.setPadding(0, 0, box / 4, 0);
        weather.setPadding(0, 0, box / 4, 0);
        // in the order chosen in settings, with a bar between neighbours
        for (String name : show) {
            if (name.equals("lamp") && !Lamp.available(c)) continue;
            if (name.equals("battery")) {
                addView(batteryIcon);
                addView(battery);
            } else if (name.equals("weather")) {
                addView(weatherIcon);
                addView(weather);
            } else {
                TextView button = label(icons, color);
                button.setTextSize(20);
                button.setPadding(0, 0, 0, 0);
                button.setMinWidth(box + box / 2);
                lamp = new Lamp(c, theme, button);
                addView(button);
            }
        }
        for (View v : new View[] {weatherIcon, weather}) {
            v.setOnClickListener(x -> tapWeather());
            v.setOnLongClickListener(x -> {
                askCity();
                return true;
            });
        }
    }

    void start() {
        if (lamp != null) lamp.start();
        if (showBattery) {
            Intent now = getContext().registerReceiver(power, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            listening = true;
            if (now != null) drawBattery(now);
        }
        drawWeather();
        refresh();
    }

    void stop() {
        if (lamp != null) lamp.stop();
        if (listening) getContext().unregisterReceiver(power);
        listening = false;
        if (waiting != null) {
            stopLocating();
            fetching = false;
        }
    }

    /** The answer to the location prompt, passed on by the activity. */
    void onLocationAnswer(boolean granted) {
        if (!granted) {
            toast("No location access. Long-press the weather to type a city instead.");
        }
        drawWeather();
        refresh();
    }

    private boolean manual() {
        return prefs.contains("city");
    }

    private boolean allowed() {
        return getContext().checkSelfPermission(LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void drawBattery(Intent i) {
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        if (level < 0 || scale <= 0) {
            batteryIcon.setText("");
            battery.setText("bat ?");
            return;
        }
        boolean plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        int percent = level * 100 / scale;
        batteryIcon.setText(Format.batteryIcon(percent, plugged));
        battery.setText(percent + "%");
    }

    private void drawWeather() {
        if (weather == null) return; // during construction
        weather.setVisibility(VISIBLE);
        weatherIcon.setVisibility(VISIBLE);
        weatherIcon.setText("");
        weather.setContentDescription(null);
        if (!manual() && !allowed()) {
            weather.setText("enable weather");
            return;
        }
        if (!manual() && problem != null) {
            weather.setText("no location");
            return;
        }
        long age = System.currentTimeMillis() - prefs.getLong("at", 0);
        if (!prefs.contains("temp") || age > TOO_OLD) {
            weather.setText(fetching ? "weather..." : "no weather");
            return;
        }
        int code = prefs.getInt("code", -1);
        boolean f = theme.prefs.getString("weatherUnit", "C").equals("F");
        float celsius = prefs.getFloat("temp", 0);
        String degrees = Math.round(f ? celsius * 9 / 5 + 32 : celsius) + (f ? "\u00b0F" : "\u00b0C");
        String show = theme.prefs.getString("weatherShow", "icon");
        weatherIcon.setText(Format.skyIcon(code));
        weather.setText(degrees);
        // what to show; problems above stay readable whatever is chosen
        weather.setVisibility(show.equals("icon") ? GONE : VISIBLE);
        weatherIcon.setVisibility(show.equals("temp") ? GONE : VISIBLE);
        weatherIcon.setContentDescription(degrees + " " + Format.sky(code));
        weather.setContentDescription(degrees + " " + Format.sky(code));
    }

    private void refresh() {
        if (!showWeather || fetching || !(manual() || allowed())) return;
        if (System.currentTimeMillis() - prefs.getLong("at", 0) < MAX_AGE) return;
        fetching = true;
        problem = null;
        drawWeather();
        if (manual()) fetch();
        else locate();
    }

    /** A recent known position if there is one, otherwise asks for a single fix. */
    private void locate() {
        LocationManager manager =
                (LocationManager) getContext().getSystemService(Context.LOCATION_SERVICE);
        try {
            Location newest = null;
            for (String provider : manager.getProviders(true)) {
                Location l = manager.getLastKnownLocation(provider);
                if (l != null && (newest == null || l.getTime() > newest.getTime())) newest = l;
            }
            if (newest != null && System.currentTimeMillis() - newest.getTime() < MAX_AGE) {
                located(newest);
                return;
            }
            Location fallback = newest;
            String provider = manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
                    ? LocationManager.NETWORK_PROVIDER
                    : manager.isProviderEnabled("fused") ? "fused" : null;
            if (provider == null) {
                located(fallback);
                return;
            }
            // all four methods are needed: before Android 11 none had a default
            waiting = new LocationListener() {
                @Override public void onLocationChanged(Location l) {
                    stopLocating();
                    located(l);
                }
                @Override public void onStatusChanged(String p, int status, Bundle extras) {}
                @Override public void onProviderEnabled(String p) {}
                @Override public void onProviderDisabled(String p) {}
            };
            timeout = () -> {
                stopLocating();
                located(fallback);
            };
            manager.requestSingleUpdate(provider, waiting, Looper.getMainLooper());
            postDelayed(timeout, LOCATE_TIMEOUT);
        } catch (SecurityException | IllegalArgumentException e) {
            stopLocating();
            fetching = false;
            problem = "Location failed: " + e.getMessage();
            drawWeather();
        }
    }

    private void stopLocating() {
        if (waiting != null) {
            ((LocationManager) getContext().getSystemService(Context.LOCATION_SERVICE))
                    .removeUpdates(waiting);
        }
        removeCallbacks(timeout);
        waiting = null;
    }

    /** Keeps one decimal only (about 10 km): enough for weather. */
    private void located(Location l) {
        if (manual()) { // a city was typed while we were waiting
            fetching = false;
            refresh();
            return;
        }
        if (l == null) {
            fetching = false;
            problem = "No location. Turn location on, or long-press to type a city.";
            drawWeather();
            return;
        }
        prefs.edit().putString("lat", String.format(Locale.ROOT, "%.1f", l.getLatitude()))
                .putString("lon", String.format(Locale.ROOT, "%.1f", l.getLongitude())).apply();
        fetch();
    }

    private void fetch() {
        String lat = prefs.getString("lat", ""), lon = prefs.getString("lon", "");
        new Thread(() -> {
            try {
                JSONObject now = get("https://api.open-meteo.com/v1/forecast?latitude=" + lat
                        + "&longitude=" + lon + "&current=temperature_2m,weather_code")
                        .getJSONObject("current");
                float temp = (float) now.getDouble("temperature_2m");
                int code = now.getInt("weather_code");
                post(() -> {
                    fetching = false;
                    // the place may have been changed while this was loading
                    if (lat.equals(prefs.getString("lat", ""))) {
                        prefs.edit().putFloat("temp", temp).putInt("code", code)
                                .putLong("at", System.currentTimeMillis()).apply();
                    }
                    drawWeather();
                    refresh();
                });
            } catch (IOException | JSONException e) {
                post(() -> {
                    fetching = false;
                    drawWeather();
                    toast("Weather failed: " + e.getMessage());
                });
            }
        }).start();
    }

    /** Allow location first; after that a tap opens the phone's weather app. */
    private void tapWeather() {
        if (!manual() && !allowed()) {
            ((Activity) getContext()).requestPermissions(new String[] {LOCATION}, LOCATION_REQUEST);
        } else if (!manual() && problem != null) {
            toast(problem);
            refresh();
        } else {
            openWeatherApp();
        }
    }

    private void openWeatherApp() {
        PackageManager pm = getContext().getPackageManager();
        Intent open = Intent.makeMainSelectorActivity(
                Intent.ACTION_MAIN, "android.intent.category.APP_WEATHER");
        if (pm.resolveActivity(open, 0) == null) {
            // few apps declare that category: look for one that calls itself weather
            open = null;
            Intent all = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo r : pm.queryIntentActivities(all, 0)) {
                String name = r.activityInfo.packageName + " " + r.loadLabel(pm);
                if (name.toLowerCase(Locale.ROOT).contains("weather")) {
                    open = pm.getLaunchIntentForPackage(r.activityInfo.packageName);
                    break;
                }
            }
        }
        if (open == null) {
            toast("No weather app found. Long-press to change the place.");
            return;
        }
        try {
            getContext().startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException | SecurityException e) {
            toast("Cannot open the weather app: " + e.getMessage());
        }
    }

    void askCity() {
        new Tui(getContext(), theme, "Weather place")
                .note("A city is sent to open-meteo.com to look up the weather.")
                .input(prefs.getString("city", ""), "city name", this::findCity)
                .item("[@] use my location", this::useLocation)
                .item("[ back ]", () -> {})
                .show();
    }

    private void useLocation() {
        prefs.edit().clear().apply();
        problem = null;
        drawWeather();
        if (allowed()) refresh();
        else tapWeather();
    }

    private void findCity(String name) {
        if (name.isEmpty()) return;
        new Thread(() -> {
            try {
                JSONArray results = get("https://geocoding-api.open-meteo.com/v1/search?count=1&name="
                        + URLEncoder.encode(name, "UTF-8")).optJSONArray("results");
                if (results == null || results.length() == 0) {
                    post(() -> toast("No city called \"" + name + "\". Try the city name alone."));
                    return;
                }
                JSONObject city = results.getJSONObject(0);
                String found = city.getString("name");
                String where = found + ", " + city.optString("admin1") + " " + city.optString("country_code");
                String lat = String.format(Locale.ROOT, "%.2f", city.getDouble("latitude"));
                String lon = String.format(Locale.ROOT, "%.2f", city.getDouble("longitude"));
                post(() -> {
                    prefs.edit().clear().putString("city", found)
                            .putString("lat", lat).putString("lon", lon).apply();
                    toast("Weather for " + where);
                    drawWeather();
                    refresh();
                });
            } catch (IOException | JSONException e) {
                post(() -> toast("City lookup failed: " + e.getMessage()));
            }
        }).start();
    }

    private static JSONObject get(String address) throws IOException, JSONException {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(10_000);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            return new JSONObject(out.toString("UTF-8"));
        } finally {
            c.disconnect();
        }
    }

    private void toast(String message) {
        Toast.makeText(getContext(), message, Toast.LENGTH_LONG).show();
    }

    private TextView label(Typeface font, int color) {
        TextView v = new TextView(getContext());
        v.setTypeface(font);
        theme.style(v);
        v.setTextSize(14);
        v.setTextColor(color);
        v.setGravity(Gravity.CENTER);
        float d = getResources().getDisplayMetrics().density;
        v.setPadding((int) (8 * d), 0, (int) (8 * d), 0);
        v.setMinHeight(0); // it sits in the bar
        return v;
    }
}
