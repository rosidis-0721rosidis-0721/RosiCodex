package cn.rosidis.codex;

import static cn.rosidis.codex.Catalog.require;

import static net.kyori.adventure.text.format.NamedTextColor.*;

import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;

import java.util.*;

/**
 * Standalone narrative. Stable era numbers are never added to the regular catalog or its completion
 * count.
 */
record Chronicle(String title, String author, List<Chapter> chapters) {
    static final String COMMAND = "/rosicodex history";
    static final List<String> NUMBERS =
            List.of("序章", "第一纪元", "第二纪元", "第三纪元", "第四纪元", "第五纪元", "第六纪元", "第七纪元");
    static final List<NamedTextColor> INKS =
            List.of(
                    DARK_GRAY,
                    DARK_GRAY,
                    DARK_RED,
                    DARK_GREEN,
                    DARK_AQUA,
                    DARK_RED,
                    DARK_PURPLE,
                    DARK_AQUA);

    record Chapter(
            int number, String name, String subtitle, List<String> sites, List<String> pages) {
        boolean initial() {
            return number == 0 || number == 7;
        }

        String label() {
            return NUMBERS.get(number) + " · " + name;
        }

        boolean reached(Catalog catalog, Archive a, UUID who) {
            if (initial() || a.hasEra(who, number)) return true;
            for (String ref : sites) {
                String id = catalog.resolve(ref);
                if (a.first(who, id) > 0 || (!ref.equals(id) && a.first(who, ref) > 0)) return true;
            }
            return false;
        }

        List<String> leads(Catalog c) {
            var names = new LinkedHashSet<String>();
            for (String key : sites) {
                var e = c.entries.get(c.resolve(key));
                if (e != null && !e.boss()) names.add(e.name());
            }
            if (names.isEmpty()) return List.of("相关遗迹暂未收录");
            var rows = new ArrayList<String>();
            rows.add(names.size() == 1 ? "到访这处遗迹后解锁" : "到访其中任意一处后解锁");
            for (String name : names) rows.add("· " + name);
            return List.copyOf(rows);
        }

        Book book(String title, String author) {
            var out = new ArrayList<Component>();
            for (int i = 0; i < pages.size(); i++) {
                var top =
                        Component.text(
                                        NUMBERS.get(number)
                                                + "  "
                                                + (i + 1)
                                                + "/"
                                                + pages.size()
                                                + "\n",
                                        DARK_GRAY)
                                .append(Component.text(name + "\n\n", INKS.get(number)));
                out.add(
                        top.append(Component.text(pages.get(i) + "\n\n", BLACK))
                                .append(
                                        Component.text("〈 史册目录 〉", DARK_AQUA)
                                                .clickEvent(ClickEvent.runCommand(COMMAND))));
            }
            return Book.book(Component.text(title + " · " + name), Component.text(author), out);
        }
    }

    static void keys(Map<?, ?> node, String... allowed) {
        var accepted = Set.of(allowed);
        for (var key : node.keySet()) require(accepted.contains(key), "未知字段 " + key);
    }

    static String text(Map<?, ?> row, String key, int limit) {
        String val = Catalog.str(row, key);
        require(
                !val.isBlank()
                        && val.codePointCount(0, val.length()) <= limit
                        && val.chars().noneMatch(Character::isISOControl),
                "请检查 " + key + "，限 " + limit + " 字，不能有换行");
        return val;
    }

    private static List<String> pages(Object field, String label) {
        require(field instanceof List<?> list && !list.isEmpty(), label + " 缺少正文 pages");
        List<String> pages = new ArrayList<>();
        for (Object o : (List<?>) field) {
            require(
                    o instanceof String s && !s.isBlank() && s.length() <= 2400,
                    label + " 的每段应为 1–2400 个字符的文字");
            String s = ((String) o).strip().replace("\r\n", "\n").replace('\r', '\n');
            require(
                    s.chars().noneMatch(c -> c != '\n' && Character.isISOControl(c)),
                    label + " 正文含有非法控制字符");
            var lines = Books.wrap(s);
            for (int i = 0; i < lines.size(); i += 8) {
                String page =
                        String.join("\n", lines.subList(i, Math.min(i + 8, lines.size()))).strip();
                if (!page.isBlank()) pages.add(page);
                require(pages.size() <= 80, label + " 正文过长，排版后每章最多 80 页");
            }
        }
        require(!pages.isEmpty(), label + " 没有可读正文");
        return List.copyOf(pages);
    }

    static Chronicle parse(String raw) {
        var root = Catalog.parse(raw);
        keys(root, "format", "title", "author", "chapters");
        require(Integer.valueOf(1).equals(root.get("format")), "格式版本须为 1");
        require(root.get("chapters") instanceof List<?> l && l.size() == 8, "chapters 须包含序章和七个纪元");
        Chapter[] sorted = new Chapter[8];
        for (var o : (List<?>) root.get("chapters")) {
            require(o instanceof Map<?, ?>, "章节必须是键值表");
            var m = (Map<?, ?>) o;
            keys(m, "era", "name", "subtitle", "sites", "pages");
            require(m.get("era") instanceof Integer, "era 须为 0–7 的整数");
            int n = (Integer) m.get("era");
            require(n >= 0 && n <= 7 && sorted[n] == null, "纪元编号越界或重复 " + n);
            var ids = new LinkedHashSet<String>();
            if (n == 0 || n == 7) require(!m.containsKey("sites"), "序章和第七纪元不能设置门槛");
            else {
                require(
                        m.get("sites") instanceof List<?> list
                                && !list.isEmpty()
                                && list.size() <= 8,
                        NUMBERS.get(n) + " 须有 1–8 个探索地点");
                for (var id : (List<?>) m.get("sites")) {
                    require(
                            id instanceof String s
                                    && s.matches(
                                            "[a-z0-9_]{1,48}|[a-z][a-z0-9_]{0,31}:[a-z][a-z0-9_]{0,63}")
                                    && ids.add(s),
                            NUMBERS.get(n) + " 的地点重复或格式错误 " + id);
                }
            }
            sorted[n] =
                    new Chapter(
                            n,
                            text(m, "name", 9),
                            text(m, "subtitle", 24),
                            List.copyOf(ids),
                            pages(m.get("pages"), NUMBERS.get(n)));
        }
        return new Chronicle(text(root, "title", 12), text(root, "author", 16), List.of(sorted));
    }

    List<String> missing(Catalog c) {
        Set<String> absent = new LinkedHashSet<>();
        for (var ch : chapters)
            for (String key : ch.sites) {
                var e = c.entries.get(c.resolve(key));
                if (e == null || e.boss()) absent.add(key);
            }
        return List.copyOf(absent);
    }

    // Never award a visit, kill, payment or secret for reading. Reuse confirmed visits only.
    List<Chapter> unlock(Catalog c, Archive a, UUID who) {
        var added = new ArrayList<Chapter>();
        for (var ch : chapters) {
            if (!ch.initial()
                    && !a.hasEra(who, ch.number())
                    && ch.reached(c, a, who)
                    && a.openEra(who, ch.number())) added.add(ch);
        }
        return List.copyOf(added);
    }

    int count(Archive a, UUID who) {
        int total = 0;
        for (var ch : chapters)
            if (ch.number() != 0 && (ch.initial() || a.hasEra(who, ch.number()))) total++;
        return total;
    }

    static int number(String token) {
        return token != null && token.matches("[0-7]") ? token.charAt(0) - '0' : -1;
    }

    Optional<Book> read(Archive a, UUID who, int n) {
        if (n < 0 || n >= chapters.size()) return Optional.empty();
        var ch = chapters.get(n);
        if (!ch.initial() && !a.hasEra(who, n)) return Optional.empty();
        return Optional.of(ch.book(title, author));
    }
}
