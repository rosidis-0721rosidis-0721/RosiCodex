package cn.rosidis.codex;

import static cn.rosidis.codex.Route.Tab;

import static net.kyori.adventure.text.format.NamedTextColor.*;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;

import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

final class Menu implements Listener {
    private final RosiCodex app;

    Menu(RosiCodex app) {
        this.app = app;
    }

    private static Component text(String s, NamedTextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    private static final class View implements InventoryHolder {
        final UUID user;
        final Catalog version;
        final Inventory inv;
        final Map<Integer, Consumer<Player>> actions = new HashMap<>();
        final AtomicBoolean busy = new AtomicBoolean();

        View(Player p, Catalog c, String title) {
            version = c;
            user = p.getUniqueId();
            inv = Bukkit.createInventory(this, 54, text(title, DARK_GRAY));
            var bg = item(Material.BLACK_STAINED_GLASS_PANE, " ", GRAY, List.of());
            for (int i = 0; i < 54; i++)
                if (i < 9 || i >= 45 || i % 9 == 0 || i % 9 == 8) inv.setItem(i, bg);
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }

        void put(
                int slot,
                Material icon,
                String label,
                NamedTextColor color,
                List<String> lines,
                Consumer<Player> action) {
            inv.setItem(slot, item(icon, label, color, lines));
            if (action != null) actions.put(slot, action);
        }
    }

    private static ItemStack item(
            Material icon, String title, NamedTextColor color, List<String> lore) {
        var i = new ItemStack(icon);
        var meta = i.getItemMeta();
        meta.displayName(text(title, color));
        meta.lore(lore.stream().map(s -> text(s, s.startsWith("›") ? AQUA : GRAY)).toList());
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        i.setItemMeta(meta);
        return i;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void click(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof View v)) return;
        boolean denied = e.isCancelled();
        e.setCancelled(true);
        if (denied
                || !(e.getWhoClicked() instanceof Player p)
                || !v.user.equals(p.getUniqueId())
                || e.getClick() != ClickType.LEFT
                || e.getRawSlot() < 0
                || e.getRawSlot() >= 54) return;
        var act = v.actions.get(e.getRawSlot());
        if (act == null || !v.busy.compareAndSet(false, true)) return;
        p.getScheduler()
                .run(
                        app,
                        t -> {
                            try {
                                if (!p.isOnline()
                                        || p.getOpenInventory().getTopInventory().getHolder(false)
                                                != v) return;
                                if (v.version != app.catalog) {
                                    p.closeInventory();
                                    p.sendMessage("目录已更新，请重新打开。");
                                    return;
                                }
                                act.accept(p);
                            } finally {
                                v.busy.set(false);
                            }
                        },
                        null);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void drag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof View) e.setCancelled(true);
    }

    static NamedTextColor color(Section s) {
        return switch (s) {
            case OVERWORLD -> GREEN;
            case END -> LIGHT_PURPLE;
            case NETHER -> RED;
            case SPECIAL -> GOLD;
        };
    }

    private static String display(Catalog.Entry e) {
        return e.name();
    }

    private void home(Player p, Route route) {
        var c = app.catalog;
        var v = new View(p, c, c.title + " · " + route.tab().title);
        v.put(
                4,
                Material.WRITABLE_BOOK,
                c.title,
                GOLD,
                List.of("左键选择板块", "进入后可切换遗迹、首领、寻迹和进度"),
                null);
        for (Section sec : Section.values()) {
            var dest = route.in(sec);
            var buildings = dest.tab(Tab.PLACES).entries(c);
            var bosses = dest.tab(Tab.BOSS).entries(c);
            List<String> lore = new ArrayList<>();
            if (buildings.isEmpty()) lore.add("暂无");
            else {
                lore.add("遗迹 " + buildings.size() + "  ·  首领 " + bosses.size());
                for (var e : buildings.stream().limit(5).toList()) lore.add("· " + display(e));
                if (buildings.size() > 5) lore.add("… 另有 " + (buildings.size() - 5) + " 项");
                lore.add("› 查看" + route.tab().title);
            }
            v.put(
                    sec.slot,
                    sec.icon,
                    sec.title + (buildings.isEmpty() ? " · 暂无" : ""),
                    color(sec),
                    lore,
                    q -> show(q, dest));
        }
        v.put(40, Material.KNOWLEDGE_BOOK, "全册进度", AQUA, progress(p, null), null);
        v.put(49, Material.BARRIER, "合上书卷", RED, List.of(), Player::closeInventory);
        p.openInventory(v.inv);
    }

    List<String> progress(Player p, Section section) {
        var a = app.archive;
        var c = app.catalog;
        var u = p.getUniqueId();
        int places = 0, bosses = 0, found = 0, won = 0;
        long total = 0;
        for (var e : c.entries.values()) {
            if (section != null && c.location(e).section() != section) continue;
            if (e.boss()) {
                bosses++;
                int n = a.kills(u, e.id());
                total += n;
                if (n > 0) won++;
            } else {
                places++;
                if (a.first(u, e.id()) > 0) found++;
            }
        }
        if (places + bosses == 0) return List.of("暂无");
        return List.of(
                "已探索建筑  " + found + " / " + places,
                "已击败首领  " + won + " / " + bosses,
                "累计击败  " + total + " 次",
                "图鉴完成  " + (100 * (found + won) / (places + bosses)) + "%");
    }

    void show(Player p, Route route) {
        if (route.section() == null) {
            home(p, route);
            return;
        }
        var c = app.catalog;
        var a = app.archive;
        UUID id = p.getUniqueId();
        var sec = route.section();
        var list = route.entries(c);
        int pages = Route.pages(list.size());
        if (route.page() < 0 || route.page() >= pages) {
            show(p, route.at(0));
            return;
        }
        var v =
                new View(
                        p,
                        c,
                        sec.title
                                + " · "
                                + route.tab().title
                                + (pages > 1 ? "  " + (route.page() + 1) + "/" + pages : ""));
        Material[] icons = {
            Material.MAP, Material.DRAGON_HEAD, Material.COMPASS, Material.KNOWLEDGE_BOOK
        };
        for (var tab : Tab.values()) {
            boolean selected = tab == route.tab();
            v.put(
                    1 + tab.ordinal() * 2,
                    icons[tab.ordinal()],
                    (selected ? "◆ " : "") + tab.title,
                    selected ? color(sec) : WHITE,
                    tab == Tab.STATS
                            ? progress(p, sec)
                            : List.of("› " + sec.title + " · " + tab.title),
                    q -> show(q, route.tab(tab)));
        }
        if (list.isEmpty())
            v.put(
                    22,
                    Material.GRAY_DYE,
                    "暂无",
                    GRAY,
                    List.of("当前板块暂无" + route.tab().title + "条目"),
                    null);
        int firstSlot = route.page() * Route.CAPACITY;
        int size = Math.min(Route.CAPACITY, list.size() - firstSlot);
        for (int k = 0; k < size; k++) {
            var e = list.get(firstSlot + k);
            long first = a.first(id, e.id());
            int kills = a.kills(id, e.id());
            var lines = new ArrayList<String>();
            lines.add(e.boss() ? c.entries.get(e.parent()).name() : e.where());
            if (e.boss() && sec == Section.SPECIAL) lines.add("生成维度 · " + c.location(e).label());
            boolean done = e.boss() ? kills > 0 : first > 0;
            boolean locating = route.tab() == Tab.LOCATE;
            boolean available =
                    !e.price().isEmpty() && c.location(e).accepts(p.getWorld().getEnvironment());
            if (locating) {
                e.price().forEach((m, n) -> lines.add(Price.label(m) + " × " + n));
                lines.add(
                        e.price().isEmpty()
                                ? "未开放定位"
                                : !available ? "请前往对应维度，当前不扣费" : "› 查看报价，不会立即扣款");
            } else {
                if (e.boss()) lines.add(kills > 0 ? "累计击败 " + kills + " 次 · 残页解封" : "尚未击败 · 残页封存");
                else lines.add(first == 0 ? "尚未发现 · 战利品封存" : "首次到访 " + Books.date(first));
                lines.add("› 阅读成书");
            }
            int slot = Route.slot(k, size);
            v.put(
                    slot,
                    e.icon(),
                    display(e),
                    locating ? (available ? GOLD : GRAY) : done ? GREEN : WHITE,
                    lines,
                    q -> {
                        if (locating) find(q, e, route);
                        else {
                            q.closeInventory();
                            Books.read(c, a, q, e, route);
                        }
                    });
        }
        v.put(
                49,
                Material.BOOKSHELF,
                "返回四大板块",
                AQUA,
                List.of("› " + c.title),
                q -> home(q, new Route(null, Tab.PLACES, 0)));
        if (route.page() > 0)
            v.put(
                    45,
                    Material.ARROW,
                    "上一页",
                    WHITE,
                    List.of(),
                    q -> show(q, route.at(route.page() - 1)));
        if (route.page() + 1 < pages)
            v.put(
                    53,
                    Material.ARROW,
                    "下一页",
                    WHITE,
                    List.of(),
                    q -> show(q, route.at(route.page() + 1)));
        p.openInventory(v.inv);
    }

    private boolean ready(Player p) {
        if (p.getGameMode() != GameMode.SURVIVAL && p.getGameMode() != GameMode.ADVENTURE) {
            p.sendMessage("请以生存或冒险模式使用寻迹。");
            return false;
        }
        long left =
                app.archive.last(p.getUniqueId())
                        + app.catalog.cooldown * 1000L
                        - System.currentTimeMillis();
        if (left > 0) {
            p.sendMessage("寻迹冷却还剩 " + ((left + 999) / 1000) + " 秒。");
            return false;
        }
        return true;
    }

    private void find(Player p, Catalog.Entry e, Route route) {
        if (app.catalog.entries.get(e.id()) != e) return;
        if (!app.catalog.location(e).accepts(p.getWorld().getEnvironment())) {
            p.sendMessage("该遗迹只在" + app.catalog.location(e).label() + "登记定位，未扣费。");
            return;
        }
        if (e.price().isEmpty() || !ready(p)) return;
        var at = p.getLocation();
        UUID world = at.getWorld().getUID();
        var catalog = app.catalog;
        p.closeInventory();
        int fromX = at.getBlockX(), fromZ = at.getBlockZ();
        p.sendMessage("正在检索本世界的遗迹记录……");
        app.getServer()
                .getAsyncScheduler()
                .runNow(
                        app,
                        t -> {
                            var found = app.archive.nearest(world, e.id(), fromX, fromZ);
                            p.getScheduler()
                                    .run(
                                            app,
                                            task -> {
                                                if (!p.isOnline()
                                                        || !p.getWorld().getUID().equals(world)
                                                        || catalog != app.catalog) return;
                                                if (found == null) {
                                                    p.sendMessage("本世界尚未记录该遗迹，未扣费。");
                                                    return;
                                                }
                                                if (found.contains(
                                                        p.getLocation().getBlockX(),
                                                        p.getLocation().getBlockY(),
                                                        p.getLocation().getBlockZ())) {
                                                    p.sendMessage("你已在最近的这处遗迹内，未扣费。");
                                                    return;
                                                }
                                                if (p.getOpenInventory().getTopInventory().getType()
                                                        != InventoryType.CRAFTING) return;
                                                quote(p, e, found, route);
                                            },
                                            null);
                        });
    }

    private void quote(Player p, Catalog.Entry e, Archive.Site site, Route route) {
        var v = new View(p, app.catalog, "确认寻迹 · " + e.name());
        long deadline = System.currentTimeMillis() + 30000;
        int slot = 10;
        for (var cost : e.price().entrySet()) {
            if (slot == 17) slot = 19;
            v.put(
                    slot++,
                    cost.getKey(),
                    Price.label(cost.getKey()) + " × " + cost.getValue(),
                    GOLD,
                    List.of("普通原版材料 · 从主背包及快捷栏扣除"),
                    null);
        }
        v.put(
                4,
                e.icon(),
                e.name(),
                AQUA,
                List.of("本世界已记录的最近一处", "可能已被探索或拆除，不保证有剩余物资", "提供范围中心坐标，不传送，不自动解锁", "30 秒内有效"),
                null);
        v.put(
                30,
                Material.RED_STAINED_GLASS_PANE,
                "取消",
                RED,
                List.of("不会扣除材料"),
                q -> show(q, route));
        v.put(
                32,
                Material.LIME_STAINED_GLASS_PANE,
                "确认支付全部材料",
                GREEN,
                List.of("› 购买坐标，成交后不可撤销"),
                q -> {
                    q.closeInventory();
                    if (app.catalog != v.version
                            || System.currentTimeMillis() >= deadline
                            || !q.getWorld().getUID().equals(site.world())
                            || !app.catalog.location(e).accepts(q.getWorld().getEnvironment())) {
                        q.sendMessage("报价已失效，未扣费。");
                        return;
                    }
                    if (!ready(q)) return;
                    var l = q.getLocation();
                    if (site.contains(l.getBlockX(), l.getBlockY(), l.getBlockZ())) {
                        q.sendMessage("已到达遗迹，未扣费。");
                        return;
                    }
                    if (!Price.pay(q.getInventory(), e.price())) {
                        q.sendMessage("材料不足或带有自定义数据，未扣费。");
                        return;
                    }
                    app.archive.paid(q.getUniqueId(), System.currentTimeMillis());
                    q.sendMessage(
                            text(
                                    "✦ "
                                            + e.name()
                                            + "  ·  "
                                            + q.getWorld().getName()
                                            + "  ·  "
                                            + site.coords(),
                                    GOLD));
                    q.sendMessage(text("记录中心仅供导航，请勿按此坐标直接传送。", YELLOW));
                });
        p.openInventory(v.inv);
    }
}
