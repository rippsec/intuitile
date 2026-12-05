package dev.intuitile.launcher;

/** Pure formatting and arithmetic, kept free of Android classes so it can be tested. */
final class Format {
    private Format() {}

    /** m:ss, or h:mm:ss from one hour on. */
    static String time(long ms) {
        long s = Math.max(0, ms) / 1000;
        String ss = (s % 60 < 10 ? "0" : "") + s % 60;
        if (s < 3600) return s / 60 + ":" + ss;
        long m = s / 60 % 60;
        return s / 3600 + ":" + (m < 10 ? "0" : "") + m + ":" + ss;
    }

    /** Where playback is now, given the last reported position and how long ago that was. */
    static long position(long reported, float speed, long elapsed, long duration) {
        long now = reported + (long) (elapsed * speed);
        return Math.max(0, Math.min(duration, now));
    }

    /** One Nerd Font (Material Design) glyph, by code point. */
    static String glyph(int codePoint) {
        return new String(Character.toChars(codePoint));
    }

    /** Battery glyph in steps of ten, or the charging one while plugged in. */
    static String batteryIcon(int percent, boolean plugged) {
        if (plugged) return glyph(0xF0084);
        int tens = Math.max(1, Math.min(10, (percent + 5) / 10));
        return glyph(tens == 10 ? 0xF0079 : 0xF0079 + tens);
    }

    /** Weather glyph matching sky(). */
    static String skyIcon(int code) {
        switch (sky(code)) {
            case "clear": return glyph(0xF0599);
            case "partly cloudy": return glyph(0xF0595);
            case "cloudy": return glyph(0xF0590);
            case "fog": return glyph(0xF0591);
            case "drizzle":
            case "rain": return glyph(0xF0597);
            case "showers": return glyph(0xF0596);
            case "snow": return glyph(0xF0598);
            case "storm": return glyph(0xF0593);
            default: return glyph(0xF0625); // unknown code: question mark
        }
    }

    /** Short words for a WMO weather code, as returned by Open-Meteo. */
    static String sky(int code) {
        if (code == 0) return "clear";
        if (code <= 2) return "partly cloudy";
        if (code == 3) return "cloudy";
        if (code == 45 || code == 48) return "fog";
        if (code >= 51 && code <= 57) return "drizzle";
        if (code >= 61 && code <= 67) return "rain";
        if (code >= 71 && code <= 77) return "snow";
        if (code >= 80 && code <= 82) return "showers";
        if (code == 85 || code == 86) return "snow";
        if (code >= 95) return "storm";
        return "code " + code;
    }

    /** "America/Argentina/Buenos_Aires" is shown as "Buenos Aires". */
    static String city(String zone) {
        return zone.substring(zone.lastIndexOf('/') + 1).replace('_', ' ');
    }
}
