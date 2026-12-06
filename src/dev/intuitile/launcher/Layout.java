package dev.intuitile.launcher;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The user's spaces (screens, left to right), which widgets each holds and which
 * one is home. A widget lives in one space at most. Free of Android classes.
 */
final class Layout {
    static final String BLANK = "widgets", SEARCH = "search", APPS = "apps", WORK = "work";
    static final String[] WIDGETS =
            {"notices", "sliders", "clock", "media", "pinned", "apps button", "work button", "sketch", "world clock", "apps tiled", "work tiled", "termux"};

    /** A built in widget, or another app's: placed ("android:7") or still to set up. */
    static boolean known(String widget) {
        return Arrays.asList(WIDGETS).contains(widget) || widget.matches("android:\\d{1,9}|gap:\\d{1,3}|fill:\\d{1,3}|terminal:\\d{1,2}")
                || widget.matches("pending:[A-Za-z0-9._$]+/[A-Za-z0-9._$]+");
    }

    static final class Space {
        String name;
        final String kind;
        final List<String> widgets = new ArrayList<>();
        Space(String kind, String name) {
            this.kind = kind;
            this.name = name;
        }
    }

    final List<Space> spaces = new ArrayList<>();
    private String home = "";

    /** Saved form: "home TAB name", then one "kind TAB name TAB widget,widget" per space. */
    static Layout parse(String text) {
        Layout l = new Layout();
        for (String line : text.split("\n")) {
            String[] part = line.split("\t", -1);
            if (part.length == 2 && part[0].equals("home")) l.home = part[1];
            if (part.length != 3 || l.find(part[1]) != null) continue;
            Space s = new Space(part[0], part[1]);
            for (String w : part[2].split(",")) {
                if (known(w) && l.where(w) == null && !s.widgets.contains(w)) {
                    s.widgets.add(w);
                }
            }
            l.spaces.add(s);
        }
        l.repair();
        return l;
    }

    /** The first layout: search, home and apps (and work, shown only if there is any). */
    static Layout starting(boolean search, List<String> homeWidgets) {
        Layout l = new Layout();
        if (search) l.spaces.add(new Space(SEARCH, SEARCH));
        Space home = new Space(BLANK, "home");
        home.widgets.addAll(homeWidgets);
        l.spaces.add(home);
        l.spaces.add(new Space(APPS, APPS));
        l.spaces.add(new Space(WORK, WORK));
        l.home = home.name;
        return l;
    }

    String text() {
        StringBuilder out = new StringBuilder("home\t").append(home).append('\n');
        for (Space s : spaces) {
            out.append(s.kind).append('\t').append(s.name).append('\t')
                    .append(String.join(",", s.widgets)).append('\n');
        }
        return out.toString();
    }

    /** There is always a blank space (it is where settings are reached) and a home. */
    private void repair() {
        if (firstBlank() == null) spaces.add(new Space(BLANK, freeName()));
        if (find(home) == null) home = firstBlank().name;
    }

    private Space firstBlank() {
        for (Space s : spaces) if (s.kind.equals(BLANK)) return s;
        return null;
    }

    Space find(String name) {
        for (Space s : spaces) if (s.name.equals(name)) return s;
        return null;
    }

    Space where(String widget) {
        for (Space s : spaces) if (s.widgets.contains(widget)) return s;
        return null;
    }

    boolean has(String kind) {
        for (Space s : spaces) if (s.kind.equals(kind)) return true;
        return false;
    }

    String home() {
        return home;
    }

    void setHome(String name) {
        if (find(name) != null) home = name;
    }

    private String freeName() {
        int n = 1;
        while (find("workspace_" + n) != null) n++;
        return "workspace_" + n;
    }

    /** A new space after the home one: blank, or one of the special kinds if absent. */
    Space add(String kind) {
        if (!kind.equals(BLANK) && has(kind)) return null;
        Space s = new Space(kind, kind.equals(BLANK) || find(kind) != null ? freeName() : kind);
        int at = spaces.indexOf(find(home));
        spaces.add(at + 1, s);
        return s;
    }

    /** False when it is the only blank space left. */
    boolean remove(String name) {
        Space s = find(name);
        if (s == null) return false;
        int blanks = 0;
        for (Space other : spaces) if (other.kind.equals(BLANK)) blanks++;
        if (s.kind.equals(BLANK) && blanks == 1) return false;
        spaces.remove(s);
        repair();
        return true;
    }

    /** Why a space cannot take this name, or null if it can. */
    String refusal(String old, String name) {
        if (name.isEmpty()) return "Give the space a name";
        if (name.contains("\t") || name.contains("\n")) return "Names are a single line";
        if (!name.equals(old) && find(name) != null) return "There is already a space called " + name;
        return null;
    }

    void rename(String old, String name) {
        Space s = find(old);
        if (s == null || refusal(old, name) != null) return;
        s.name = name;
        if (home.equals(old)) home = name;
    }

    /** Moves a space left (-1) or right (+1). */
    void move(String name, int by) {
        int from = spaces.indexOf(find(name)), to = from + by;
        if (from >= 0 && to >= 0 && to < spaces.size()) Collections.swap(spaces, from, to);
    }

    /** Puts a widget at the bottom of a blank space, taking it from wherever it was. */
    void put(String widget, String space) {
        Space to = find(space);
        if (to == null || !to.kind.equals(BLANK)) return;
        take(widget);
        to.widgets.add(widget);
    }

    void take(String widget) {
        for (Space s : spaces) s.widgets.remove(widget);
    }

    /** An unused name for another stretch of empty space. */
    String newGap() {
        int n = 1;
        while (where("gap:" + n) != null) n++;
        return "gap:" + n;
    }

    /** An unused name for another gap drawn with the widget background. */
    String newFill() {
        int n = 1;
        while (where("fill:" + n) != null) n++;
        return "fill:" + n;
    }

    /** An unused name for another terminal. */
    String newTerminal() {
        int n = 1;
        while (where("terminal:" + n) != null) n++;
        return "terminal:" + n;
    }

    /** Swaps one widget for another in the same position. */
    void replace(String old, String now) {
        Space s = where(old);
        if (s != null) s.widgets.set(s.widgets.indexOf(old), now);
    }

    /** Moves a widget up (-1) or down (+1) within its space. */
    void shift(String widget, int by) {
        Space s = where(widget);
        if (s == null) return;
        int from = s.widgets.indexOf(widget), to = from + by;
        if (to >= 0 && to < s.widgets.size()) Collections.swap(s.widgets, from, to);
    }
}
