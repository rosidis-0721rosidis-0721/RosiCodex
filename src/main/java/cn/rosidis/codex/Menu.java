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
    private final NativeSearch search;
    private final FreeLookup adminSearch;

    Menu(RosiCodex app) {
        this.app = app;
        this.search = new NativeSearch(app);
        this.adminSearch = new FreeLookup(app);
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

    void index(Player p) {
        var c = app.catalog;
        var v = new View(p, c, c.title);
        v.put(4, Material.WRITABLE_BOOK, c.title, GOLD, List.of("左键打开 · 选择板块后可翻页"), null);
        v.put(
                19,
                Material.MAP,
                "建筑",
                GREEN,
                List.of("› 浏览建筑与发现记录"),
                q -> home(q, new Route(null, Tab.PLACES, 0)));
        v.put(
                21,
                Material.DRAGON_HEAD,
                "首领",
                LIGHT_PURPLE,
                List.of("› 查看首领及击败进度"),
                q -> home(q, new Route(null, Tab.BOSS, 0)));
        v.put(
                23,
                Material.COMPASS,
                "付费寻迹",
                AQUA,
                List.of("确认费用后查找，成功才扣费", "› 选择建筑"),
                q -> home(q, new Route(null, Tab.LOCATE, 0)));
        v.put(
                25,
                Material.KNOWLEDGE_BOOK,
                "我的旅程",
                GOLD,
                progress(p, null),
                q -> home(q, new Route(null, Tab.STATS, 0)));
        v.put(38, Material.PAPER, "使用教程", WHITE, List.of("› 探索、支付与回看"), this::guide);
        v.put(40, Material.FILLED_MAP, "上次已购", AQUA, List.of("› 查看最近一笔成交"), this::receipt);
        var h = app.history.get();
        var lost = app.lost.get();
        if (h != null) {
            h.unlock(c, app.archive, p.getUniqueId());
            v.put(
                    42,
                    Material.ENCHANTED_BOOK,
                    "史册 · " + h.title(),
                    GOLD,
                    List.of("› 浏览章节"),
                    q -> history(q, -1));
        } else if (lost != null) {
            v.put(
                    42,
                    Material.FEATHER,
                    "佚书 · " + lost.title(),
                    LIGHT_PURPLE,
                    lost.summary(c, app.archive, p.getUniqueId()),
                    this::lostBook);
        }
        var extensions =
                app.pages.values().stream().filter(page -> page.owner().isEnabled()).toList();
        if (extensions.size() == 1) page(v, 31, extensions.getFirst());
        else if (!extensions.isEmpty())
            v.put(
                    31,
                    Material.ENDER_EYE,
                    "更多玩法",
                    AQUA,
                    extensions.stream().map(e -> "› " + e.title()).toList(),
                    q -> {
                        var more = new View(q, app.catalog, "图鉴 · 更多玩法");
                        for (int slot = 0; slot < extensions.size(); slot++)
                            page(more, Route.slot(slot, extensions.size()), extensions.get(slot));
                        more.put(49, Material.BOOK, "返回首页", WHITE, List.of(), this::index);
                        q.openInventory(more.inv);
                    });
        if (FreeLookup.allowed(p))
            v.put(
                    53,
                    Material.SPYGLASS,
                    "管理 · 免费查询",
                    GOLD,
                    List.of("› 查找登记点及原版结构", "包含已探索和售出地点"),
                    q -> admin(q, 0));
        v.put(49, Material.BARRIER, "关闭", RED, List.of(), Player::closeInventory);
        p.openInventory(v.inv);
    }

    private void page(View v, int slot, RosiCodex.Page page) {
        v.put(
                slot,
                page.icon(),
                page.title(),
                AQUA,
                List.of("› 进入"),
                p -> {
                    if (!page.owner().isEnabled()
                            || app.pages.get(page.owner().getName()) != page) {
                        index(p);
                        return;
                    }
                    p.closeInventory();
                    try {
                        page.action().accept(p);
                    } catch (RuntimeException | LinkageError error) {
                        p.sendMessage("这个页面暂时不可用。");
                        app.getLogger()
                                .log(
                                        java.util.logging.Level.WARNING,
                                        "Menu provider " + page.owner().getName(),
                                        error);
                    }
                });
    }

    void guide(Player p) {
        var v = new View(p, app.catalog, "图鉴 · 使用教程");
        v.put(
                11,
                Material.MAP,
                "1  探索",
                GREEN,
                List.of("选择板块，点击图标阅读条目。", "在生存或冒险模式到访可记录探索。", "› 浏览建筑"),
                q -> home(q, new Route(null, Tab.PLACES, 0)));
        v.put(
                15,
                Material.DRAGON_HEAD,
                "2  挑战",
                LIGHT_PURPLE,
                List.of("击败已登记的首领会更新进度。", "具体解锁条件由服主配置。", "› 浏览首领"),
                q -> home(q, new Route(null, Tab.BOSS, 0)));
        v.put(
                29,
                Material.COMPASS,
                "3  寻迹",
                AQUA,
                List.of("检查费用，确认后保持原位。", "找到合适地点后会自动扣除普通材料。", "不会传送或直接解锁条目。", "› 打开寻迹"),
                q -> home(q, new Route(null, Tab.LOCATE, 0)));
        v.put(
                33,
                Material.PAPER,
                "4  回看",
                GOLD,
                List.of("用 /codex target 查看上次购买。", "仅保存最近一笔，不会再次收取材料。", "› 查看已购"),
                this::receipt);
        v.put(49, Material.BOOKSHELF, "返回首页", WHITE, List.of(), this::index);
        p.openInventory(v.inv);
    }

    void receipt(Player p) {
        var site = app.archive.receipt(p.getUniqueId()).orElse(null);
        if (site == null) {
            p.sendMessage("当前没有可回看的成交记录。");
            return;
        }
        p.closeInventory();
        if (!site.world().equals(p.getWorld().getUID())) {
            var world = Bukkit.getWorld(site.world());
            p.sendMessage(
                    world == null
                            ? "上次购买的世界暂未载入。"
                            : "请在 " + world.getName() + " 使用 /codex target。");
            return;
        }
        var e = app.catalog.entries.get(site.entry());
        p.sendMessage(
                text(
                        "上次已购 · "
                                + (e == null ? site.entry() : e.name())
                                + " · X "
                                + site.cx()
                                + "  Z "
                                + site.cz(),
                        GOLD));
    }

    void lookup(Player p, String key, boolean free) {
        if (free && !FreeLookup.allowed(p)) {
            p.sendMessage(FreeLookup.DENIED);
            return;
        }
        if (key.isBlank()) {
            if (free) admin(p, 0);
            else home(p, new Route(null, Tab.LOCATE, 0));
            return;
        }
        var c = app.catalog;
        var e = c.structure(key);
        if (e == null) {
            p.sendMessage("未找到唯一的建筑条目，请用完整 ID。");
            return;
        }
        if (free) {
            p.closeInventory();
            adminSearch.find(p, c, e);
            return;
        }
        if (e.price().isEmpty()) {
            p.sendMessage("该建筑未开放付费寻迹。");
            return;
        }
        find(p, e, new Route(c.location(e).section(), Tab.LOCATE, 0));
    }

    private void admin(Player p, int page) {
        if (!FreeLookup.allowed(p)) {
            p.closeInventory();
            p.sendMessage(FreeLookup.DENIED);
            return;
        }
        var c = app.catalog;
        var list = c.list(false);
        int pages = Route.pages(list.size());
        int start = page * Route.CAPACITY;
        var v = new View(p, c, "管理 · 免费查询   " + (page + 1) + " / " + pages);
        v.put(
                4,
                Material.SPYGLASS,
                "免费查询",
                GOLD,
                List.of("含已探索、未定价及已售坐标", "只查询当前世界，不传送或标记售出"),
                null);
        int count = Math.min(Route.CAPACITY, list.size() - start);
        if (count == 0) v.put(22, Material.GRAY_DYE, "暂无建筑", GRAY, List.of(), null);
        for (int i = 0; i < count; i++) {
            var e = list.get(start + i);
            boolean present = c.location(e).accepts(p.getWorld().getEnvironment());
            v.put(
                    Route.slot(i, count),
                    e.icon(),
                    e.name(),
                    present ? AQUA : GRAY,
                    List.of(e.id(), c.location(e).label(), present ? "› 免费查找" : "请先切换维度"),
                    q -> {
                        q.closeInventory();
                        adminSearch.find(q, c, e);
                    });
        }
        if (page > 0) v.put(45, Material.ARROW, "上一页", WHITE, List.of(), q -> admin(q, page - 1));
        if (page + 1 < pages)
            v.put(53, Material.ARROW, "下一页", WHITE, List.of(), q -> admin(q, page + 1));
        v.put(49, Material.BOOKSHELF, "返回首页", GOLD, List.of(), this::index);
        p.openInventory(v.inv);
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
            var buildings =
                    dest.tab(route.tab() == Tab.LOCATE ? Tab.LOCATE : Tab.PLACES).entries(c);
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
        v.put(49, Material.BOOKSHELF, "返回首页", GOLD, List.of(), this::index);
        p.openInventory(v.inv);
    }

    private static final Material[] HISTORY_ICONS = {
        Material.WRITABLE_BOOK, Material.QUARTZ_BLOCK, Material.ANVIL, Material.NAUTILUS_SHELL,
        Material.SPYGLASS, Material.GOLDEN_SWORD, Material.BELL, Material.OAK_SAPLING
    };

    void lostBook(Player p) {
        var manuscript = app.lost.get();
        if (manuscript == null) {
            p.sendMessage("佚书暂不可用。");
            return;
        }
        var book = manuscript.render(app.catalog, app.archive, p.getUniqueId());
        p.closeInventory();
        p.openBook(book);
    }

    void history(Player p, int requested) {
        var h = app.history.get();
        if (h == null) {
            p.sendMessage("史册暂不可用。");
            return;
        }
        var c = app.catalog;
        var id = p.getUniqueId();
        var archive = app.archive;
        h.unlock(c, archive, id);
        if (requested >= 0) {
            var book = h.read(archive, id, requested);
            if (book.isEmpty()) {
                p.sendMessage(
                        Component.text(
                                "此卷尚未复原。" + String.join(" ", h.chapters().get(requested).leads(c)),
                                GOLD));
                return;
            }
            p.closeInventory();
            p.openBook(book.get());
            return;
        }
        var v = new View(p, c, "史册 · " + h.title());
        var manuscript = app.lost.get();
        if (manuscript != null) {
            v.put(
                    22,
                    Material.FEATHER,
                    "佚书 · " + manuscript.title(),
                    LIGHT_PURPLE,
                    manuscript.summary(c, archive, id),
                    this::lostBook);
        }
        for (var ch : h.chapters()) {
            int n = ch.number();
            boolean open = ch.initial() || archive.hasEra(id, n);
            var lore = new ArrayList<String>();
            if (open) {
                lore.add(ch.subtitle());
                lore.add("共 " + ch.pages().size() + " 页");
                lore.add("› 翻开此卷");
            } else {
                lore.addAll(ch.leads(c));
                lore.add("仅购买坐标不能解锁");
            }
            v.put(
                    n == 0 ? 13 : 28 + n - 1,
                    open ? HISTORY_ICONS[n] : Material.GRAY_DYE,
                    ch.label(),
                    open ? (n == 7 ? AQUA : GOLD) : GRAY,
                    lore,
                    q -> history(q, n));
        }
        v.put(
                40,
                Material.KNOWLEDGE_BOOK,
                "已复原纪元  " + h.count(archive, id) + " / 7",
                AQUA,
                List.of("七卷可以按任意顺序找回", "序章不计入进度", "阅读不会消耗物品"),
                null);
        v.put(49, Material.BOOKSHELF, "返回图鉴", GOLD, List.of(), this::index);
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
            if (route.tab() != Tab.LOCATE)
                lines.add(e.boss() ? c.entries.get(e.parent()).name() : e.where());
            if (e.boss() && sec == Section.SPECIAL) lines.add("生成维度 · " + c.location(e).label());
            boolean done = e.boss() ? kills > 0 : first > 0;
            boolean locating = route.tab() == Tab.LOCATE;
            boolean available =
                    !e.price().isEmpty() && c.location(e).accepts(p.getWorld().getEnvironment());
            if (locating) {
                e.price().forEach((m, n) -> lines.add(Price.label(m) + " × " + n));
                lines.add("过滤已有探索及售出记录，未找到不收费");
                lines.add(!available ? "请前往对应维度，当前不扣费" : "› 查看费用，确认后才查找");
            } else {
                if (e.boss())
                    lines.add(
                            "累计击败 "
                                    + kills
                                    + " 次 · "
                                    + (c.progress.open(a, id, e.id()) ? "残页解封" : "残页封存"));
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
                q -> home(q, new Route(null, route.tab(), 0)));
        v.put(47, Material.BOOK, "图鉴首页", GOLD, List.of(), this::index);
        if (route.tab() == Tab.LOCATE)
            v.put(51, Material.MAP, "上次已购", AQUA, List.of("› 查看最近一笔成交"), this::receipt);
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
        if (p.isDead()
                || (p.getGameMode() != GameMode.SURVIVAL
                        && p.getGameMode() != GameMode.ADVENTURE)) {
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
        var v = new View(p, app.catalog, "确认费用 · " + e.name());
        Location at = p.getLocation();
        var origin = new NativeSearch.Origin(p.getWorld().getUID(), at.getBlockX(), at.getBlockZ());
        long expires = System.currentTimeMillis() + 30000;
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
        v.put(4, e.icon(), e.name(), AQUA, terms(), null);
        v.put(
                30,
                Material.RED_STAINED_GLASS_PANE,
                "取消",
                RED,
                List.of("不查找，不扣费"),
                q -> show(q, route));
        v.put(
                32,
                Material.LIME_STAINED_GLASS_PANE,
                "确认查找并购买",
                GREEN,
                List.of("› 确认后查找，成功自动扣除全部材料"),
                q -> {
                    q.closeInventory();
                    if (app.catalog != v.version
                            || System.currentTimeMillis() >= expires
                            || !origin.matches(q.getLocation())
                            || !v.version.location(e).accepts(q.getWorld().getEnvironment())) {
                        q.sendMessage("确认已失效，未扣费。");
                        return;
                    }
                    if (!ready(q)) return;
                    if (!Price.available(q.getInventory(), e.price())) {
                        q.sendMessage("普通原版材料不足，未发起查询。");
                        return;
                    }
                    startLookup(q, e, v.version);
                });
        p.openInventory(v.inv);
    }

    private void startLookup(Player player, Catalog.Entry entry, Catalog version) {
        long deadline = System.currentTimeMillis() + 30000;
        search.begin(
                player,
                entry,
                offer ->
                        search.recheck(
                                player,
                                entry,
                                offer,
                                version,
                                deadline,
                                () -> checkout(player, entry, version, offer)));
    }

    private void checkout(
            Player player, Catalog.Entry entry, Catalog version, NativeSearch.Offer offer) {
        if (!ready(player)) return;
        long paidAt = System.currentTimeMillis();
        var user = player.getUniqueId();
        var result =
                app.archive.sell(
                        offer.target(),
                        user,
                        paidAt,
                        version.cooldown * 1000L,
                        () ->
                                app.catalog == version
                                        && Price.pay(player.getInventory(), entry.price()));
        if (result != Archive.Checkout.SOLD) {
            player.sendMessage("材料、地点或冷却已变化，未扣费。");
            return;
        }
        player.sendMessage(
                text(
                        "✦ "
                                + entry.name()
                                + " · "
                                + player.getWorld().getName()
                                + " · "
                                + offer.coordinates()
                                + " · 水平距离 "
                                + offer.blocks()
                                + " 格",
                        GOLD));
        player.sendMessage(text("使用 /codex target 回看最近一笔。", YELLOW));
        app.purchased(user, entry.id(), paidAt);
    }

    /** No candidate has been queried when building this screen. */
    static List<String> terms() {
        return List.of(
                "确认后保持原位，最多等待 30 秒。",
                "查找并复核成功后自动支付，失败不扣费。",
                "成交后显示坐标和距离。",
                "不传送，不保证剩余物资或自动解锁。",
                "请在 30 秒内确认。");
    }
}
