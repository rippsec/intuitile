package dev.intuitile.launcher;

import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Screen brightness and media volume. Brightness belongs to the system, so
 * changing it needs the "modify system settings" switch; volume needs nothing.
 */
final class Sliders extends LinearLayout {
    private final Theme theme;
    private final AudioManager audio;
    private final SeekBar brightness, volume;
    private boolean listening;

    private final BroadcastReceiver volumes = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { drawVolume(); }
    };
    private final ContentObserver levels = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override public void onChange(boolean self) { drawBrightness(); }
    };

    Sliders(Context c, Theme theme) {
        super(c);
        this.theme = theme;
        setOrientation(VERTICAL);
        setPadding(theme.dp(12), theme.dp(2), theme.dp(12), theme.dp(2));
        audio = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        brightness = row(983263, "Brightness");
        volume = row(984446, "Media volume");
        brightness.listener = this::setBrightness;
        volume.listener = fraction -> {
            try {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC,
                        Math.round(fraction * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), 0);
            } catch (SecurityException e) { // do not disturb can forbid it
                Toast.makeText(getContext(), "Volume: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        };
    }

    void start() {
        getContext().registerReceiver(volumes, new IntentFilter("android.media.VOLUME_CHANGED_ACTION"));
        getContext().getContentResolver().registerContentObserver(
                Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS), false, levels);
        listening = true;
        drawVolume();
        drawBrightness();
    }

    void stop() {
        if (!listening) return;
        getContext().unregisterReceiver(volumes);
        getContext().getContentResolver().unregisterContentObserver(levels);
        listening = false;
    }

    private void drawVolume() {
        volume.show((float) audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                / Math.max(1, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)));
    }

    /** The top of the system's brightness scale: usually 255, larger on some phones. */
    private static int top() {
        Resources system = Resources.getSystem();
        int id = system.getIdentifier("config_screenBrightnessSettingMaximum", "integer", "android");
        return id == 0 ? 255 : Math.max(1, system.getInteger(id));
    }

    /** The bar is squared into the scale: eyes notice steps in the dark far more. */
    private void drawBrightness() {
        int now = Settings.System.getInt(getContext().getContentResolver(),
                Settings.System.SCREEN_BRIGHTNESS, top() / 2);
        brightness.show((float) Math.sqrt(Math.min(1.0, (double) now / top())));
    }

    /** Asks for "modify system settings" if it is missing; false until it is given. */
    static boolean mayWrite(Context c) {
        if (Build.VERSION.SDK_INT < 23 || Settings.System.canWrite(c)) return true;
        Toast.makeText(c, "Allow intuitile-launcher to modify system settings to change brightness",
                Toast.LENGTH_LONG).show();
        try {
            c.startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    Uri.parse("package:" + c.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(c, "Cannot open it: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
        return false;
    }

    /** 0 to 1, squared into the scale as the slider is. */
    static float brightness(Context c) {
        int now = Settings.System.getInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, top() / 2);
        return (float) Math.sqrt(Math.min(1.0, (double) now / top()));
    }

    static void setBrightness(Context c, float fraction) {
        if (!mayWrite(c)) return;
        // adaptive brightness would undo the change at once
        Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
        Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS,
                Math.max(1, Math.round(fraction * fraction * top())));
    }

    private void setBrightness(float fraction) {
        Context c = getContext();
        if (Build.VERSION.SDK_INT >= 23 && !Settings.System.canWrite(c)) {
            Toast.makeText(c, "Allow intuitile-launcher to modify system settings to change brightness",
                    Toast.LENGTH_LONG).show();
            try {
                c.startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                        Uri.parse("package:" + c.getPackageName()))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(c, "Cannot open it: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
            drawBrightness();
            return;
        }
        // adaptive brightness would undo the change at once
        Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
        Settings.System.putInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS,
                Math.max(1, Math.round(fraction * fraction * top())));
    }

    private SeekBar row(int glyph, String name) {
        LinearLayout line = new LinearLayout(getContext());
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView icon = new TextView(getContext());
        icon.setTypeface(theme.icons);
        icon.setText(Format.glyph(glyph));
        icon.setTextSize(18);
        icon.setTextColor(theme.dim);
        icon.setGravity(Gravity.CENTER);
        theme.style(icon);
        line.addView(icon, new LayoutParams(theme.dp(36), -2));
        int[] ends = theme.barColours();
        SeekBar bar = new SeekBar(getContext(), ends[0], ends[1]);
        bar.live = true;
        bar.setContentDescription(name);
        line.addView(bar, new LayoutParams(0, theme.dp(36), 1));
        addView(line);
        return bar;
    }
}
