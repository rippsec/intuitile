package dev.intuitile.launcher;

import android.content.ActivityNotFoundException;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Map;

/** The page left of home: type, press search, and the browser or an assistant opens. */
final class WebPage {
    private final Main activity;
    private final Theme theme;

    WebPage(Main activity, Theme theme) {
        this.activity = activity;
        this.theme = theme;
    }

    /** Left of home: type, press search, and the browser opens. */
    View build() {
        LinearLayout page = activity.column();
        page.setPadding(0, activity.dp(24), 0, 0);
        page.setBackgroundColor(theme.scrim());
        activity.doubleTapLocks(page);
        activity.web = new EditText(activity);
        activity.web.setTypeface(theme.mono, Typeface.BOLD);
        theme.style(activity.web);
        activity.web.setTextSize(20);
        theme.cursor(activity.web);
        activity.web.setTextColor(theme.fg);
        activity.web.setHintTextColor(theme.fg);
        activity.web.setBackground(null);
        activity.web.setSingleLine(true);
        activity.web.setPadding(activity.dp(24), activity.dp(18), activity.dp(24), activity.dp(14));
        activity.web.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        activity.web.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        activity.web.setOnEditorActionListener((v, action, event) -> {
            searchWeb(activity.web.getText().toString());
            return true;
        });
        for (View v : new View[] {new View(activity), activity.web, new View(activity)}) {
            if (v == activity.web) {
                page.addView(v);
            } else {
                v.setBackgroundColor(theme.frame);
                page.addView(v, new LinearLayout.LayoutParams(-1, theme.stroke));
                theme.line(v);
            }
        }
        // tap to switch between engines and assistants without leaving the page
        TextView note = activity.row();
        note.setSingleLine(false);
        note.setBackground(theme.pressable());
        note.setOnClickListener(v -> chooseTarget(note));
        page.addView(note);
        drawTarget(note);
        if (!activity.tiled()) {
            theme.restyle.add(() -> page.setBackgroundColor(theme.scrim()));
            return page;
        }
        page.setPadding(0, 0, 0, 0);
        View around = activity.window(page, page.getChildAt(0));
        activity.doubleTapLocks(around);
        return around;
    }

    private String target() {
        return theme.prefs.getString("engine", Web.ENGINES[0]);
    }

    private void drawTarget(TextView note) {
        Map<String, String> all = Targets.all(activity);
        String name = all.get(target());
        if (name == null) name = "an app that was removed";
        activity.web.setHint(theme.searchHint(Targets.isEngine(target()) ? "Search the web" : "Ask"));
        note.setTextSize(14);
        note.setTextColor(theme.dim);
        note.setText("with " + name + "  \u25be");
    }

    private void chooseTarget(TextView note) {
        activity.hideKeyboard();
        Tui menu = new Tui(activity, theme, "Search with").limit(8);
        for (Map.Entry<String, String> t : Targets.all(activity).entrySet()) {
            menu.exact((t.getKey().equals(target()) ? "(*) " : "( ) ") + t.getValue(), () -> {
                theme.prefs.edit().putString("engine", t.getKey()).apply();
                drawTarget(note);
                activity.openKeyboard(activity.web);
            });
        }
        activity.track(menu.show());
    }

    /** To the browser (like xdg-open), or to the chosen app as shared text. */
    private void searchWeb(String typed) {
        if (typed.trim().isEmpty()) return;
        activity.hideKeyboard();
        try {
            activity.startActivity(Targets.send(target(), typed.trim()));
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(activity, "Cannot send it: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
