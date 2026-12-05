package dev.intuitile.launcher;

public class FormatTest {
    static void check(Object got, Object want) {
        if (!got.equals(want)) throw new AssertionError(got + " != " + want);
    }

    public static void main(String[] args) {
        check(Format.time(0), "0:00");
        check(Format.time(65_999), "1:05");
        check(Format.time(3_605_000), "1:00:05");
        check(Format.time(-5), "0:00");
        check(Format.position(10_000, 1f, 2_000, 60_000), 12_000L);
        check(Format.position(10_000, 0f, 2_000, 60_000), 10_000L);
        check(Format.position(59_000, 1f, 5_000, 60_000), 60_000L);
        check(Format.sky(0), "clear");
        check(Format.sky(51), "drizzle");
        check(Format.sky(81), "showers");
        check(Format.sky(95), "storm");
        check(Format.batteryIcon(100, false), Format.glyph(0xF0079));
        check(Format.batteryIcon(3, false), Format.glyph(0xF007A));
        check(Format.batteryIcon(50, false), Format.glyph(0xF007E));
        check(Format.batteryIcon(50, true), Format.glyph(0xF0084));
        check(Format.skyIcon(0), Format.glyph(0xF0599));
        check(Format.skyIcon(63), Format.glyph(0xF0597));
        check(Format.skyIcon(40), Format.glyph(0xF0625));
        check(Format.city("America/Argentina/Buenos_Aires"), "Buenos Aires");
        check(Format.city("UTC"), "UTC");
        System.out.println("FormatTest ok");
    }
}
