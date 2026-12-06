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
    static final String[] MODULES = {"time", "notifications", "camera", "mic", "ringer", "network",
            "volume", "brightness", "weather", "lamp", "battery", "spaces", "settings"};

    private final Theme theme;
    private TextView ringer, network, batteryIcon, percent, star;
    /** The weather and the lamp, which have their own work to do; may be absent. */
    final List<StatusRow> rows = new ArrayList<>();
    StatusRow weather;
    private int battery = -1;
    private boolean plugged, listening;
    private int unread;
    /** Tapping the star: shows which apps have something unread. */
    Runnable onStar, onSettings, onSpaces;
    private TextView volume, light, camera, mic;
    private Level volumeLevel, lightLevel;

    /** A thin upright bar showing a level from 0 to 1. */
    private final class Level extends View {
        float value;
        Level(Context c) { super(c); }
        @Override protected void onDraw(android.graphics.Canvas c) {
            // a slim bar in the middle of a wider column: the column is what the finger hits
            android.graphics.Paint p = new android.graphics.Paint();
            float w = theme.dp(5), left = (getWidth() - w) / 2, top = (getHeight() - theme.dp(18)) / 2f;
            float h = theme.dp(18);
            p.setColor(theme.press);
            c.drawRect(left, top, left + w, top + h, p);
            p.setColor(volume != null && this == volumeLevel && muted() ? theme.dim : theme.fg);
            c.drawRect(left, top + h * (1 - value), left + w, top + h, p);
        }
    }

    private boolean muted() {
        AudioManager a = audio();
        return a.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
                || android.os.Build.VERSION.SDK_INT >= 23 && a.isStreamMute(AudioManager.STREAM_MUSIC);
    }

    private int red() {
        return Palette.light(theme.bg) ? 0xffc62828 : 0xffff5f5f;
    }
    private final java.util.Set<String> cameras = new java.util.HashSet<>();
    private android.hardware.camera2.CameraManager.AvailabilityCallback cameraWatch;
    private Object micWatch;
    private final android.database.ContentObserver brightnessWatch =
            new android.database.ContentObserver(new android.os.Handler(android.os.Looper.getMainLooper())) {
                @Override public void onChange(boolean self) { draw(); }
            };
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
        // the first module on the left; the rest on the right, sliding sideways when they
        // do not all fit
        LinearLayout right = new LinearLayout(c);
        right.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        android.widget.HorizontalScrollView slide = new android.widget.HorizontalScrollView(c);
        slide.setFillViewport(true); // short rows still sit at the right end
        slide.setScrollbarFadingEnabled(false);
        slide.setScrollBarSize(theme.dp(2));
        slide.addView(right, new android.widget.FrameLayout.LayoutParams(-2, -1));
        boolean first = true;
        for (String module : order(theme)) {
            if (!on(theme, module)) continue;
            View v = module(c, module);
            if (v == null) continue;
            // each module owns a column the full height of the bar: taps need not hit the glyph
            v.setMinimumWidth(theme.dp(40));
            if (first) addView(v, new LayoutParams(-2, -1));
            else right.addView(v, new LayoutParams(-2, -1));
            first = false;
        }
        addView(slide, new LayoutParams(0, -1, 1));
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
                network = icon(c);
                network.setContentDescription("Network settings");
                network.setOnClickListener(v -> open(android.os.Build.VERSION.SDK_INT >= 29
                        ? new Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                        : new Intent(Settings.ACTION_WIRELESS_SETTINGS)));
                return network;
            case "settings":
                TextView gear = icon(c);
                gear.setText(Format.glyph(0xF0493));
                gear.setContentDescription("Launcher settings");
                gear.setOnClickListener(v -> { if (onSettings != null) onSettings.run(); });
                return gear;
            case "spaces":
                TextView spaces = icon(c);
                spaces.setText(Format.glyph(0xEAE4));
                spaces.setContentDescription("Spaces: add and arrange");
                spaces.setOnClickListener(v -> { if (onSpaces != null) onSpaces.run(); });
                return spaces;
            case "camera":
                camera = icon(c);
                camera.setText(Format.glyph(0xF0100));
                camera.setContentDescription("Camera");
                return camera;
            case "mic":
                if (android.os.Build.VERSION.SDK_INT < 24) return null;
                mic = icon(c);
                mic.setText(Format.glyph(0xF036C));
                mic.setContentDescription("Microphone");
                return mic;
            case "volume":
                return control(c, volume = icon(c), true);
            case "brightness":
                return control(c, light = icon(c), false);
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
                StatusRow row = new StatusRow(c, theme, Collections.singletonList(module));
                rows.add(row);
                if (module.equals("weather")) weather = row;
                return row;
            default:
                return null;
        }
    }

    private void open(Intent i) {
        try {
            getContext().startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (android.content.ActivityNotFoundException e) {
            android.widget.Toast.makeText(getContext(), "Cannot open it: " + e.getMessage(),
                    android.widget.Toast.LENGTH_LONG).show();
        }
    }

    private AudioManager audio() {
        return (AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
    }

    private float level(boolean sound) {
        if (!sound) return Sliders.brightness(getContext());
        AudioManager a = audio();
        return (float) a.getStreamVolume(AudioManager.STREAM_MUSIC)
                / Math.max(1, a.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
    }

    private void set(boolean sound, float f) {
        if (!sound) {
            Sliders.setBrightness(getContext(), Math.max(0.02f, f));
            return;
        }
        AudioManager a = audio();
        a.setStreamVolume(AudioManager.STREAM_MUSIC,
                Math.round(f * a.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), 0);
    }

    /** Volume mutes or unmutes; brightness switches Night Light. */
    private void tap(boolean sound) {
        Context c = getContext();
        if (sound) {
            AudioManager a = audio();
            int now = a.getStreamVolume(AudioManager.STREAM_MUSIC);
            boolean silent = now == 0 || android.os.Build.VERSION.SDK_INT >= 23
                    && a.isStreamMute(AudioManager.STREAM_MUSIC);
            android.content.SharedPreferences p = theme.prefs;
            if (silent) {
                // explicitly on again, at the level it had: a toggle can stick at zero
                if (android.os.Build.VERSION.SDK_INT >= 23) {
                    a.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
                } else {
                    a.setStreamMute(AudioManager.STREAM_MUSIC, false);
                }
                if (a.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
                    a.setStreamVolume(AudioManager.STREAM_MUSIC, Math.max(1, p.getInt("lastVolume",
                            a.getStreamMaxVolume(AudioManager.STREAM_MUSIC) / 3)), 0);
                }
            } else {
                p.edit().putInt("lastVolume", now).apply();
                if (android.os.Build.VERSION.SDK_INT >= 23) {
                    a.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0);
                } else {
                    a.setStreamMute(AudioManager.STREAM_MUSIC, true);
                }
            }
        } else {
            toggleNight();
        }
        draw();
    }

    static final String NIGHT = "night_display_activated";

    private boolean night() {
        return Settings.Secure.getInt(getContext().getContentResolver(), NIGHT, 0) == 1;
    }

    /**
     * Night Light on or off, at once. Android lets only apps given WRITE_SECURE_SETTINGS
     * change it (once, over adb); without that a note says how, and nothing opens.
     */
    private void toggleNight() {
        Context c = getContext();
        if (c.checkCallingOrSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Settings.Secure.putInt(c.getContentResolver(), NIGHT, night() ? 0 : 1);
            draw();
            return;
        }
        android.widget.Toast.makeText(c, "Android needs this once, from a computer: adb shell pm grant "
                + c.getPackageName() + " android.permission.WRITE_SECURE_SETTINGS",
                android.widget.Toast.LENGTH_LONG).show();
    }

    private boolean adaptive() {
        return Settings.System.getInt(getContext().getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                0) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC;
    }

    /**
     * Tap for one thing. Slide on the level bar at once, or on the icon along the
     * slider's way (or after holding, either way) to change the level.
     */
    private View control(Context c, TextView icon, boolean sound) {
        LinearLayout box = new LinearLayout(c);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.addView(icon);
        Level level = new Level(c);
        if (sound) volumeLevel = level;
        else lightLevel = level;
        LayoutParams thin = new LayoutParams(theme.dp(16), -1);
        thin.rightMargin = theme.dp(2);
        box.addView(level, thin);
        box.setGravity(Gravity.CENTER);
        box.setContentDescription(sound ? "Volume: tap to mute, slide to change"
                : "Brightness: tap for Night Light, slide to change");
        int slop = android.view.ViewConfiguration.get(c).getScaledTouchSlop();
        float[] from = new float[3]; // where the finger went down (x, y), the level then
        android.util.DisplayMetrics screen = c.getResources().getDisplayMetrics();
        boolean[] held = {false};
        Runnable hold = () -> {
            held[0] = true;
            box.getParent().requestDisallowInterceptTouchEvent(true);
            box.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            from[2] = level(sound);
        };
        boolean[] slid = {false}; // sliding began without a hold
        box.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    from[0] = e.getRawX();
                    from[1] = e.getRawY();
                    held[0] = slid[0] = false;
                    if (e.getX() >= level.getLeft() - theme.dp(4)) {
                        // on the level bar: it slides from the first move, nothing to wait for
                        hold.run();
                        slid[0] = true;
                        return true;
                    }
                    box.postDelayed(hold, android.view.ViewConfiguration.getLongPressTimeout());
                    return true;
                case android.view.MotionEvent.ACTION_MOVE:
                    boolean across = theme.prefs.getString("sliderAxis", "vertical").equals("horizontal");
                    if (!held[0]) {
                        float dx = e.getRawX() - from[0], dy = e.getRawY() - from[1];
                        if (Math.hypot(dx, dy) > slop) {
                            box.removeCallbacks(hold);
                            // up or down on the icon slides it too; sideways is left to the bar,
                            // which scrolls that way
                            if (!across && Math.abs(dy) > Math.abs(dx)) {
                                hold.run();
                                slid[0] = true;
                                from[1] = e.getRawY();
                            }
                        }
                        return true;
                    }
                    // up or right is more; a short move goes a long way: the whole range
                    // in about a fingertip's travel, as there is little room above the bar
                    float moved = across ? e.getRawX() - from[0] : from[1] - e.getRawY();
                    float f = Math.max(0, Math.min(1, from[2] + moved / theme.dp(70)));
                    set(sound, f);
                    draw();
                    return true;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    box.removeCallbacks(hold);
                    boolean still = Math.hypot(e.getRawX() - from[0], e.getRawY() - from[1]) <= slop;
                    if ((!held[0] || slid[0]) && still
                            && e.getActionMasked() == android.view.MotionEvent.ACTION_UP) {
                        tap(sound);
                    }
                    held[0] = slid[0] = false;
                    return true;
                default:
                    return true;
            }
        });
        return box;
    }

    void start() {
        IntentFilter f = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        f.addAction(ConnectivityManager.CONNECTIVITY_ACTION);
        f.addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED);
        f.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
        f.addAction("android.media.VOLUME_CHANGED_ACTION"); // not public, but sent by every phone
        // the battery state is sticky: it is handed back right away
        Intent now = getContext().registerReceiver(changes, f);
        listening = true;
        if (now != null && Intent.ACTION_BATTERY_CHANGED.equals(now.getAction())) read(now);
        draw();
        for (StatusRow r : rows) r.start();
        Context c = getContext();
        if (light != null) {
            c.getContentResolver().registerContentObserver(
                    Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS), false, brightnessWatch);
            c.getContentResolver().registerContentObserver(
                    Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS_MODE), false, brightnessWatch);
            c.getContentResolver().registerContentObserver(
                    Settings.Secure.getUriFor(NIGHT), false, brightnessWatch);
        }
        if (camera != null) {
            // a camera that is "unavailable" is one some app has open
            cameraWatch = new android.hardware.camera2.CameraManager.AvailabilityCallback() {
                @Override public void onCameraAvailable(String id) { cameras.remove(id); drawSensors(); }
                @Override public void onCameraUnavailable(String id) { cameras.add(id); drawSensors(); }
            };
            ((android.hardware.camera2.CameraManager) c.getSystemService(Context.CAMERA_SERVICE))
                    .registerAvailabilityCallback(cameraWatch, new android.os.Handler(android.os.Looper.getMainLooper()));
        }
        if (mic != null && android.os.Build.VERSION.SDK_INT >= 24) {
            AudioManager.AudioRecordingCallback watch = new AudioManager.AudioRecordingCallback() {
                @Override public void onRecordingConfigChanged(
                        List<android.media.AudioRecordingConfiguration> now) {
                    mic.setTextColor(now.isEmpty() ? theme.fg : red());
                }
            };
            micWatch = watch;
            audio().registerAudioRecordingCallback(watch, new android.os.Handler(android.os.Looper.getMainLooper()));
            // red while an app records, plain otherwise
            mic.setTextColor(audio().getActiveRecordingConfigurations().isEmpty() ? theme.fg : red());
        }
    }

    private void drawSensors() {
        if (camera != null) camera.setTextColor(cameras.isEmpty() ? theme.fg : red());
    }

    void stop() {
        if (listening) getContext().unregisterReceiver(changes);
        listening = false;
        for (StatusRow r : rows) r.stop();
        Context c = getContext();
        if (light != null) c.getContentResolver().unregisterContentObserver(brightnessWatch);
        if (cameraWatch != null) {
            ((android.hardware.camera2.CameraManager) c.getSystemService(Context.CAMERA_SERVICE))
                    .unregisterAvailabilityCallback(cameraWatch);
            cameraWatch = null;
            cameras.clear();
        }
        if (micWatch != null && android.os.Build.VERSION.SDK_INT >= 24) {
            audio().unregisterAudioRecordingCallback((AudioManager.AudioRecordingCallback) micWatch);
            micWatch = null;
        }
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
            boolean offline = plane || net == null || !net.isConnected();
            network.setText(Format.glyph(plane ? 983069 : offline ? 984490
                    : net.getType() == ConnectivityManager.TYPE_WIFI ? 984489 : 984226));
            network.setTextColor(offline ? theme.dim : theme.fg);
        }
        if (volume != null) {
            boolean off = muted();
            float v = level(true);
            volume.setText(Format.glyph(off ? 0xF0581 : v < 0.34f ? 0xF057F : v < 0.67f ? 0xF0580 : 0xF057E));
            volume.setTextColor(off ? theme.dim : theme.fg); // off is grey
            volumeLevel.value = off ? 0 : v;
            volumeLevel.invalidate();
        }
        if (light != null) {
            float b = level(false);
            // a moon while Night Light is on
            light.setText(Format.glyph(night() ? 0xF0594 : adaptive() ? 0xF00E1
                    : b < 0.34f ? 0xF00DE : b < 0.67f ? 0xF00DF : 0xF00E0));
            lightLevel.value = b;
            lightLevel.invalidate();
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
        v.setMinWidth(theme.dp(40));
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
