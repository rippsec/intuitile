package dev.intuitile.launcher;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;

/**
 * Saved connections to other computers; a tap opens one in Termux. Termux's own
 * builds (F-Droid, GitHub) run the command directly once allowed; the Play build
 * accepts no commands from other apps, so the command is copied and Termux opened.
 */
final class TermuxWidget {
    static final String TERMUX = "com.termux";
    static final String PERMISSION = "com.termux.permission.RUN_COMMAND";
    static final int PERMISSION_REQUEST = 7;

    private TermuxWidget() {}

    static List<Hosts.Host> hosts(Theme theme) {
        return Hosts.parse(theme.prefs.getString("hosts", ""));
    }

    static View build(Main activity, Theme theme) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(theme.widgetBox());
        box.setPadding(0, activity.dp(4), 0, activity.dp(4));
        List<Hosts.Host> all = hosts(theme);
        if (all.isEmpty()) {
            TextView add = activity.text("[+] add a connection", 15, theme.dim);
            add.setGravity(Gravity.CENTER);
            add.setMinHeight(activity.dp(44));
            add.setBackground(theme.pressable());
            add.setOnClickListener(v -> new SettingsMenu(activity).show("widget:termux"));
            box.addView(add);
        }
        for (Hosts.Host h : all) {
            TextView row = activity.row();
            row.setTextSize(16);
            row.setMinHeight(activity.dp(44));
            android.text.SpannableString s = new android.text.SpannableString(
                    Format.glyph(0xF018D) + "  " + h.name);
            s.setSpan(new android.text.style.TypefaceSpan("monospace") {
                @Override public void updateDrawState(android.text.TextPaint p) { p.setTypeface(theme.icons); }
                @Override public void updateMeasureState(android.text.TextPaint p) { p.setTypeface(theme.icons); }
            }, 0, Format.glyph(0xF018D).length(), 0);
            row.setText(s);
            row.setBackground(theme.pressable());
            row.setContentDescription("Connect to " + h.name);
            row.setOnClickListener(v -> connect(activity, h));
            box.addView(row);
        }
        return box;
    }

    /** Whether this Termux takes commands from other apps. */
    static boolean direct(Context c) {
        Intent run = new Intent("com.termux.RUN_COMMAND").setClassName(TERMUX, TERMUX + ".app.RunCommandService");
        return c.getPackageManager().resolveService(run, 0) != null;
    }

    static void connect(Main activity, Hosts.Host h) {
        PackageManager pm = activity.getPackageManager();
        Intent open = pm.getLaunchIntentForPackage(TERMUX);
        if (open == null) {
            toast(activity, "Termux is not installed");
            return;
        }
        if (direct(activity)) {
            if (activity.checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED) {
                activity.requestPermissions(new String[] {PERMISSION}, PERMISSION_REQUEST);
                toast(activity, "Allow intuitile to run commands in Termux, then tap again");
                return;
            }
            Intent run = new Intent("com.termux.RUN_COMMAND")
                    .setClassName(TERMUX, TERMUX + ".app.RunCommandService")
                    .putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
                    .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", new String[] {"-lc", h.command})
                    .putExtra("com.termux.RUN_COMMAND_BACKGROUND", false)
                    .putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0");
            try {
                if (Build.VERSION.SDK_INT >= 26) activity.startForegroundService(run);
                else activity.startService(run);
                activity.stayHere();
                return;
            } catch (RuntimeException e) {
                // falls through to copying; most often allow-external-apps is not set in Termux
                toast(activity, "Termux refused: set allow-external-apps = true in its termux.properties");
            }
        }
        ClipboardManager clip = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
        clip.setPrimaryClip(ClipData.newPlainText(h.name, h.command));
        toast(activity, "Copied \"" + h.command + "\": hold in Termux and paste");
        try {
            activity.stayHere();
            activity.startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException e) {
            toast(activity, "Cannot open Termux: " + e.getMessage());
        }
    }

    private static void toast(Context c, String s) {
        Toast.makeText(c, s, Toast.LENGTH_LONG).show();
    }
}
