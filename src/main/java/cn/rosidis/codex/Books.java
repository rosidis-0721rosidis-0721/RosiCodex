package cn.rosidis.codex;

import static net.kyori.adventure.text.format.NamedTextColor.*;

import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;

import org.bukkit.entity.Player;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

final class Books {
    static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.of("Asia/Shanghai"));

    static String date(long millis) {
        return TIME.format(Instant.ofEpochMilli(millis));
    }

    private final List<Component> pages = new ArrayList<>();
    private final String back;

    Books(Route route) {
        back = route.command();
    }

    static List<String> wrap(String text) {
        List<String> lines = new ArrayList<>();
        StringBuilder row = new StringBuilder();
        int width = 0;
        for (int ch : text.codePoints().toArray()) {
            int n = ch < 128 ? 7 : 10;
            if (ch == '\n' || width + n > 108) {
                lines.add(row.toString());
                row.setLength(0);
                width = 0;
            }
            if (ch != '\n') {
                row.appendCodePoint(ch);
                width += n;
            }
        }
        if (!row.isEmpty() || lines.isEmpty()) lines.add(row.toString());
        return lines;
    }

    void section(String name, String content, NamedTextColor color) {
        if (content == null || content.isBlank()) return;
        var lines = wrap(content);
        for (int i = 0; i < lines.size() && pages.size() < 95; i += 8) {
            Component page =
                    Component.text(name + (i == 0 ? "" : " · 续") + "\n\n", color)
                            .append(
                                    Component.text(
                                            String.join(
                                                            "\n",
                                                            lines.subList(
                                                                    i,
                                                                    Math.min(lines.size(), i + 8)))
                                                    + "\n\n",
                                            BLACK))
                            .append(
                                    Component.text("〈 返回目录 〉", DARK_AQUA)
                                            .clickEvent(ClickEvent.runCommand(back)));
            pages.add(page);
        }
    }

    static void read(Catalog c, Archive a, Player p, Catalog.Entry e, Route route) {
        p.openBook(render(c, a, p.getUniqueId(), e, route));
    }

    static Book render(Catalog c, Archive a, UUID user, Catalog.Entry e, Route route) {
        var b = new Books(route);
        long when = a.first(user, e.boss() ? e.parent() : e.id());
        int kills = a.kills(user, e.id());
        String first = e.boss() ? "已击败 " + kills + " 次" : when > 0 ? "首次到访\n" + date(when) : "尚未到访";
        b.section(
                c.location(e).section().title + " · " + (e.boss() ? "首领志" : "遗迹志"),
                e.name()
                        + "\n"
                        + (e.boss()
                                ? c.entries.get(e.parent()).name() + "\n" + c.location(e).label()
                                : e.where())
                        + "\n\n"
                        + first,
                DARK_RED);
        b.section("旧闻", e.story(), DARK_PURPLE);
        b.section(e.boss() ? "交战记录" : "生成规则", e.rules(), DARK_AQUA);
        if (!e.boss()) {
            if (!c.children(e.id()).isEmpty())
                b.section(
                        "驻守者",
                        String.join(
                                "、", c.children(e.id()).stream().map(Catalog.Entry::name).toList()),
                        DARK_PURPLE);
            if (!e.loot().isEmpty())
                b.section(
                        "战利品", when > 0 ? e.loot() : "亲自到访这处遗迹后，可以阅读详细物资记录。购买坐标不会自动解锁。", DARK_RED);
        }
        if (e.boss() && !e.loot().isEmpty())
            b.section("首领掉落", when > 0 ? e.loot() : "探索对应建筑后解锁掉落记录。", DARK_RED);
        if (!e.secret().isBlank()) {
            boolean show = e.boss() ? kills > 0 : when > 0;
            b.section(
                    show ? "残页" : "封存的残页",
                    show
                            ? e.secret()
                            : e.boss() ? "亲手完成最后一击，解锁这段往事。组合首领须击败最后存活的一员。" : "到访此地后再翻开这一页。",
                    DARK_PURPLE);
        }
        return Book.book(Component.text(e.name()), Component.text(c.title), b.pages);
    }
}
