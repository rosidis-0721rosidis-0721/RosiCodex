package cn.rosidis.codex;

import static cn.rosidis.codex.Catalog.require;

import static net.kyori.adventure.text.format.NamedTextColor.*;

import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;

import java.util.*;
import java.util.regex.*;

/** A separate damaged manuscript. Only the visible, plain text is sent to a reader. */
final class LostBook {
    static final String COMMAND = "/rosicodex lost";
    private static final String WAIT = "pending", ALL = "all";
    private static final Pattern SLOT =
            Pattern.compile("〔([a-z][a-z0-9_]{0,23})[|]([^〔〕|\\r\\n]+)〕");
    private static final String BLOCK = "█";
    static final String SITE_ID = "[a-z0-9_]{1,48}|[a-z][a-z0-9_]{0,31}:[a-z][a-z0-9_]{0,63}";

    private record Page(String heading, String body) {}

    private final String title, author;
    private final Map<String, String> seals;
    private final List<Page> pages;
    private final boolean ending;

    private LostBook(
            String title,
            String author,
            Map<String, String> seals,
            List<Page> pages,
            boolean ending) {
        this.title = title;
        this.author = author;
        this.seals = Collections.unmodifiableMap(new LinkedHashMap<>(seals));
        this.pages = List.copyOf(pages);
        this.ending = ending;
    }

    String title() {
        return title;
    }

    int pageCount() {
        return pages.size();
    }

    int live() {
        return (int) seals.values().stream().filter(s -> !WAIT.equals(s)).count();
    }

    boolean reserved() {
        return live() < seals.size();
    }

    boolean appearsAt(Catalog c, String site) {
        for (String ref : seals.values())
            if (!WAIT.equals(ref) && c.resolve(ref).equals(site)) return true;
        return false;
    }

    // A never-published reading is represented by literal block characters, never hidden JSON.
    private static String mask(String s) {
        return BLOCK.repeat(s.codePointCount(0, s.length()));
    }

    private static String substitute(String raw, Set<String> seen, boolean complete) {
        return SLOT.matcher(raw)
                .replaceAll(
                        m ->
                                Matcher.quoteReplacement(
                                        (ALL.equals(m.group(1))
                                                        ? complete
                                                        : seen.contains(m.group(1)))
                                                ? m.group(2)
                                                : mask(m.group(2))));
    }

    private static void checkFit(String val, String heading) {
        String[] lines = val.split("\n", -1);
        require(lines.length <= 8, heading + " 单页超过八行");
        for (String line : lines) require(Books.wrap(line).size() == 1, heading + " 行过长，请手动换行");
    }

    static LostBook parse(String raw) {
        var doc = Catalog.parse(raw);
        Chronicle.keys(doc, "format", "title", "author", "seals", "ending-ready", "leaves");
        require(Integer.valueOf(1).equals(doc.get("format")), "佚书格式版本须为 1");
        String name = Chronicle.text(doc, "title", 9), author = Chronicle.text(doc, "author", 16);
        require(doc.get("ending-ready") instanceof Boolean, "ending-ready 需要 true 或 false");
        boolean ready = Boolean.TRUE.equals(doc.get("ending-ready"));
        require(
                doc.get("seals") instanceof Map<?, ?> defs && !defs.isEmpty() && defs.size() <= 48,
                "需指定 1–48 组缺文");
        Map<String, String> seals = new LinkedHashMap<>();
        for (var row : ((Map<?, ?>) doc.get("seals")).entrySet()) {
            require(
                    row.getKey() instanceof String key
                            && key.matches("[a-z][a-z0-9_]{0,23}")
                            && !ALL.equals(key),
                    "佚书印记名称不合规");
            require(
                    row.getValue() instanceof String value && value.matches(SITE_ID),
                    "遗迹 ID 或 pending 无效");
            seals.put((String) row.getKey(), (String) row.getValue());
        }
        require(!ready || !seals.containsValue(WAIT), "仍有预留印记，不能开放末段");
        require(doc.get("leaves") instanceof List<?> list && !list.isEmpty(), "缺少卷叶 leaves");
        List<Page> pages = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (Object leaf : (List<?>) doc.get("leaves")) {
            require(leaf instanceof Map<?, ?>, "卷叶格式错误");
            var row = (Map<?, ?>) leaf;
            Chronicle.keys(row, "name", "pages");
            var heading = Chronicle.text(row, "name", 10);
            require(
                    row.get("pages") instanceof List<?> texts && !texts.isEmpty(),
                    heading + " 未填写正文");
            for (Object obj : (List<?>) row.get("pages")) {
                require(obj instanceof String s && !s.isBlank() && s.length() <= 2048, "无效书页");
                var body = ((String) obj).strip().replace("\r\n", "\n").replace('\r', '\n');
                require(
                        body.chars().noneMatch(v -> v != '\n' && Character.isISOControl(v)),
                        "含无效控制字符");
                var m = SLOT.matcher(body);
                while (m.find()) {
                    String group = m.group(1), hidden = m.group(2);
                    require(ALL.equals(group) || seals.containsKey(group), "未定义的印记 " + group);
                    used.add(group);
                    boolean withheld = ALL.equals(group) ? !ready : WAIT.equals(seals.get(group));
                    require(
                            !hidden.isBlank()
                                    && (withheld ? hidden.matches("█+") : !hidden.contains(BLOCK)),
                            heading + " 预留处只写 █，开放后填入完整文字");
                }
                String rest = SLOT.matcher(body).replaceAll("");
                require(
                        rest.indexOf('〔') < 0
                                && rest.indexOf('〕') < 0
                                && !rest.contains("|")
                                && !rest.contains(BLOCK),
                        heading + " 印记标记损坏或有未绑定的黑块");
                checkFit(substitute(body, Set.of(), false), heading);
                checkFit(substitute(body, seals.keySet(), true), heading);
                pages.add(new Page(heading, body));
                require(pages.size() <= 80, "佚书至多 80 页");
            }
        }
        require(used.containsAll(seals.keySet()), "有印记未用于正文");
        require(used.contains(ALL) && pages.getLast().body().contains("〔all|"), "末页需有全遗迹解锁的末段");
        return new LostBook(name, author, seals, pages, ready);
    }

    List<String> missing(Catalog c) {
        var missing = new LinkedHashSet<String>();
        for (String id : seals.values())
            if (!WAIT.equals(id)) {
                var e = c.entries.get(c.resolve(id));
                if (e == null || e.boss()) missing.add(id);
            }
        return List.copyOf(missing);
    }

    // Read the existing visit records. Do not create a second advancement or award anything.
    private Set<String> seen(Catalog c, Archive a, UUID user) {
        var found = new HashSet<String>();
        for (var seal : seals.entrySet()) {
            var ref = seal.getValue();
            if (WAIT.equals(ref)) continue;
            var e = c.entries.get(c.resolve(ref));
            if (e != null
                    && !e.boss()
                    && (a.first(user, e.id()) > 0
                            || (!ref.equals(e.id()) && a.first(user, ref) > 0)))
                found.add(seal.getKey());
        }
        return found;
    }

    List<String> summary(Catalog c, Archive a, UUID user) {
        if (live() == 0)
            return List.of("部分文字尚未公开。", "暂未配置可解锁的印记。", "› 翻阅 · " + pages.size() + " 页");
        var found = seen(c, a, user);
        var lines = new ArrayList<String>();
        lines.add("已校补  " + found.size() + " / " + live() + " 处印记");
        if (!ending) lines.add("末段尚未出土");
        else if (found.size() == seals.size()) lines.add("已得全本");
        else lines.add("校全印记后显出末段");
        var next = new LinkedHashSet<String>();
        for (var s : seals.entrySet()) {
            if (found.contains(s.getKey()) || WAIT.equals(s.getValue())) continue;
            var e = c.entries.get(c.resolve(s.getValue()));
            next.add(e == null || e.boss() ? "未收录的遗迹" : e.name());
        }
        next.stream().limit(4).forEach(n -> lines.add("· " + n));
        if (next.size() > 4) lines.add("另有 " + (next.size() - 4) + " 处遗迹");
        lines.add("› 翻阅 · " + pages.size() + " 页");
        return List.copyOf(lines);
    }

    Book render(Catalog c, Archive a, UUID who) {
        var visible = seen(c, a, who);
        boolean complete = ending && !reserved() && visible.size() == seals.size();
        List<Component> out = new ArrayList<>(pages.size());
        int index = 0;
        for (Page p : pages) {
            String value = substitute(p.body(), visible, complete);
            var ink = Component.text(value + "\n\n", BLACK);
            var top =
                    Component.text(title + "  " + (++index) + "/" + pages.size() + "\n", DARK_GRAY)
                            .append(Component.text(p.heading() + "\n\n", DARK_RED));
            out.add(
                    top.append(ink)
                            .append(
                                    Component.text("〈 返回图鉴 〉", DARK_AQUA)
                                            .clickEvent(ClickEvent.runCommand("/codex"))));
        }
        return Book.book(Component.text(title), Component.text(author), out);
    }
}
