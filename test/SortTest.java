package dev.intuitile.launcher;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class SortTest {
    static Sort.Item item(String label, long installed, int launches) {
        return new Sort.Item() {
            public String label() { return label; }
            public long installed() { return installed; }
            public int launches() { return launches; }
        };
    }

    static Sort.Item opened(String label, long when) {
        return new Sort.Item() {
            public String label() { return label; }
            public long installed() { return 0; }
            public int launches() { return 0; }
            public long opened() { return when; }
        };
    }

    static void check(Sort sort, String expected) {
        List<Sort.Item> items = new ArrayList<>(Arrays.asList(
                item("b", 3, 0), item("c", 1, 5), item("a", 1, 0)));
        items.sort(sort.order());
        StringBuilder got = new StringBuilder();
        for (Sort.Item i : items) got.append(i.label());
        if (!got.toString().equals(expected)) throw new AssertionError(sort + ": " + got);
    }

    public static void main(String[] args) {
        check(Sort.NAME_AZ, "abc");
        check(Sort.NAME_ZA, "cba");
        check(Sort.DATE, "bac");
        check(Sort.USAGE, "cab");
        // most recently opened first; never opened ones last, by name
        List<Sort.Item> recent = new ArrayList<>(Arrays.asList(
                opened("b", 0), opened("c", 200), opened("a", 0), opened("d", 900)));
        recent.sort(Sort.RECENT.order());
        StringBuilder got = new StringBuilder();
        for (Sort.Item i : recent) got.append(i.label());
        if (!got.toString().equals("dcab")) throw new AssertionError("RECENT: " + got);
        System.out.println("SortTest ok");
    }
}
