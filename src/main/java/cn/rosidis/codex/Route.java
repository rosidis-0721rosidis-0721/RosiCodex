package cn.rosidis.codex;

import java.util.*;

record Route(Section section, Tab tab, int page) {
    enum Tab {
        PLACES("遗迹志"),
        BOSS("首领志"),
        LOCATE("寻迹"),
        STATS("我的旅程");
        final String title;

        Tab(String title) {
            this.title = title;
        }

        String token() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private static final int[] SLOTS = {
        10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34
    };

    static final int CAPACITY = SLOTS.length;

    static int slot(int k, int size) {
        if (size < 1 || size > CAPACITY || k < 0 || k >= size) throw new IllegalArgumentException();
        return size <= 4 ? 22 - (size - 1) + k * 2 : SLOTS[k];
    }

    static int pages(int n) {
        return Math.max(1, (n + CAPACITY - 1) / CAPACITY);
    }

    static Route parse(String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("home"))
            return new Route(null, Tab.PLACES, 0);
        if (args.length > 3) throw new IllegalArgumentException();
        Tab tab = Tab.valueOf(args[0].toUpperCase(Locale.ROOT));
        var s = args.length < 2 ? null : Section.parse(args[1]);
        int p = args.length < 3 ? 1 : Integer.parseInt(args[2]);
        if (p < 1 || p > 10000) throw new IllegalArgumentException();
        return new Route(s, tab, p - 1);
    }

    String command() {
        return "/rosicodex "
                + tab.token()
                + (section == null ? "" : " " + section.token() + " " + (page + 1));
    }

    Route in(Section s) {
        return new Route(s, tab, 0);
    }

    Route tab(Tab next) {
        return new Route(section, next, 0);
    }

    Route at(int index) {
        return new Route(section, tab, index);
    }

    List<Catalog.Entry> entries(Catalog c) {
        if (section == null) return List.of();
        return c.entries.values().stream()
                .filter(e -> c.location(e).section() == section)
                .filter(e -> tab != Tab.LOCATE || !e.price().isEmpty())
                .filter(e -> tab == Tab.STATS || e.boss() == (tab == Tab.BOSS))
                .toList();
    }
}
