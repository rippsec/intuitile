package dev.intuitile.launcher;

/** Colour presets: background, text, dim text, lines. Kept free of Android classes. */
final class Palette {
    static final String[] ROLES = {"widget background", "text", "dim text", "accent"};
    static final String[] NAMES = {
            "bspwn", "turbo c", "phosphor", "amber", "paper", "iceberg", "hackthebox",
            "gruvbox", "nord", "dracula", "tokyo night", "catppuccin", "everforest",
            "rose pine", "one dark", "monokai", "solarized dark", "solarized light"};
    private static final int[][] PRESETS = {
            {0xff111214, 0xffe6e3dd, 0xff808080, 0xff55575e},
            {0xff0000a8, 0xffffff55, 0xffa8a8a8, 0xff55ffff},
            {0xff0c110c, 0xff9be29b, 0xff5c8a5c, 0xff3d5c3d},
            {0xff14100a, 0xffffc266, 0xff99743d, 0xff664e29},
            {0xffeeeae0, 0xff1d2024, 0xff6b6b6b, 0xffa0a0a0},
            {0xff161821, 0xffc6c8d1, 0xff6b7089, 0xff444b71},
            {0xff141d2b, 0xffa4b1cd, 0xff666f89, 0xff9fef00},
            {0xff282828, 0xffebdbb2, 0xff928374, 0xff665c54},
            {0xff2e3440, 0xffeceff4, 0xff7b88a1, 0xff4c566a},
            {0xff282a36, 0xfff8f8f2, 0xff6272a4, 0xff44475a},
            {0xff1a1b26, 0xffc0caf5, 0xff565f89, 0xff3b4261},
            {0xff1e1e2e, 0xffcdd6f4, 0xff7f849c, 0xff45475a},
            {0xff2d353b, 0xffd3c6aa, 0xff859289, 0xff4f585e},
            {0xff191724, 0xffe0def4, 0xff6e6a86, 0xff403d52},
            {0xff282c34, 0xffabb2bf, 0xff5c6370, 0xff3e4451},
            {0xff272822, 0xfff8f8f2, 0xff75715e, 0xff49483e},
            {0xff002b36, 0xff93a1a1, 0xff586e75, 0xff073642},
            {0xfffdf6e3, 0xff586e75, 0xff93a1a1, 0xffd3cbb7},
    };

    private Palette() {}

    /** Capitalises a menu row, skipping a leading marker such as "[x] " or "< ". */
    static String title(String row) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("^(\\[.\\] |\\(.\\) |\\d+\\. |< |\\[ )?").matcher(row);
        int at = m.find() ? m.end() : 0;
        if (at >= row.length()) return row;
        return row.substring(0, at) + Character.toUpperCase(row.charAt(at)) + row.substring(at + 1);
    }

    static int[] preset(String name) {
        for (int i = 0; i < NAMES.length; i++) {
            if (NAMES[i].equals(name)) return PRESETS[i].clone();
        }
        return PRESETS[0].clone();
    }

    /** "#rrggbb" or "rrggbb" as an opaque colour, or null if it is neither. */
    static Integer parse(String text) {
        String hex = text.trim();
        if (hex.startsWith("#")) hex = hex.substring(1);
        if (!hex.matches("[0-9a-fA-F]{6}")) return null;
        return 0xff000000 | Integer.parseInt(hex, 16);
    }

    static String hex(int colour) {
        return String.format("#%06x", colour & 0xffffff);
    }

    /** Stretches (factor above 1) or flattens each channel around mid grey. */
    static int contrast(int colour, float factor) {
        int out = 0xff000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            int c = Math.round(((colour >> shift & 0xff) - 128) * factor + 128);
            out |= Math.max(0, Math.min(255, c)) << shift;
        }
        return out;
    }

    /** WCAG contrast ratio between two colours, from 1 to 21. */
    static double ratio(int a, int b) {
        double x = luminance(a), y = luminance(b);
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }

    private static double luminance(int colour) {
        double[] weight = {0.0722, 0.7152, 0.2126};
        double sum = 0;
        for (int i = 0; i < 3; i++) {
            double c = (colour >> i * 8 & 0xff) / 255.0;
            sum += weight[i] * (c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4));
        }
        return sum;
    }

    /**
     * A dark theme in the picture's own hues (what pywal does for a desktop):
     * background, text, dim text and lines, with the text kept readable.
     */
    static int[] fromPixels(int[] pixels) {
        long r = 0, g = 0, b = 0;
        double[] weight = new double[24], sat = new double[24];
        double[] hueSum = new double[24];
        for (int p : pixels) {
            r += p >> 16 & 0xff;
            g += p >> 8 & 0xff;
            b += p & 0xff;
            float[] c = hsv(p);
            int bin = Math.min(23, (int) (c[0] / 15));
            double w = c[1] * c[1] * c[2];
            weight[bin] += w;
            sat[bin] += w * c[1];
            hueSum[bin] += w * c[0];
        }
        int n = Math.max(1, pixels.length);
        float[] mean = hsv(0xff000000 | (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n));
        int best = 0;
        for (int i = 1; i < 24; i++) if (weight[i] > weight[best]) best = i;
        boolean colourful = weight[best] > n * 0.005;
        float accentHue = colourful ? (float) (hueSum[best] / weight[best]) : mean[0];
        float accentSat = colourful ? (float) Math.max(0.55, sat[best] / weight[best]) : mean[1];

        int back = rgb(mean[0], Math.min(mean[1], 0.45f), 0.11f);
        int text = readable(mean[0], Math.min(mean[1], 0.10f), 0.90f, back, 7);
        int dim = readable(mean[0], Math.min(mean[1], 0.18f), 0.55f, back, 3.5);
        int line = readable(accentHue, Math.min(accentSat, 0.85f), 0.85f, back, 3);
        return new int[] {back, text, dim, line};
    }

    /** Lightens (then pales) a colour until it stands out enough from the background. */
    private static int readable(float h, float s, float v, int back, double wanted) {
        int c = rgb(h, s, v);
        while (ratio(c, back) < wanted && (v < 1 || s > 0)) {
            if (v < 1) v = Math.min(1, v + 0.05f);
            else s = Math.max(0, s - 0.05f);
            c = rgb(h, s, v);
        }
        return c;
    }

    static float[] hsv(int colour) {
        float r = (colour >> 16 & 0xff) / 255f, g = (colour >> 8 & 0xff) / 255f, b = (colour & 0xff) / 255f;
        float max = Math.max(r, Math.max(g, b)), span = max - Math.min(r, Math.min(g, b));
        float h = span == 0 ? 0 : max == r ? (g - b) / span : max == g ? 2 + (b - r) / span : 4 + (r - g) / span;
        return new float[] {(h * 60 + 360) % 360, max == 0 ? 0 : span / max, max};
    }

    static int rgb(float h, float s, float v) {
        int out = 0xff000000;
        for (int i = 0, n = 5; i < 3; i++, n -= 2) {
            float k = (n + h / 60) % 6;
            float c = v - v * s * Math.max(0, Math.min(1, Math.min(k, 4 - k)));
            out |= Math.round(c * 255) << (16 - 8 * i);
        }
        return out;
    }

    static boolean light(int colour) {
        return 299 * (colour >> 16 & 0xff) + 587 * (colour >> 8 & 0xff)
                + 114 * (colour & 0xff) > 150_000;
    }
}
