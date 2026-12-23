package cn.rosidis.codex;

import io.papermc.paper.command.brigadier.*;

import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

public final class RosiCodex extends JavaPlugin {
    volatile Catalog catalog;
    Archive archive;
    volatile Bridge bridge;
    private Menu menu;
    HistoryStore history;
    LostStore lost;
    private Explore explore;
    private Path home, path;
    private volatile boolean fallback;

    @Override
    public void onEnable() {
        try {
            home = PublicLayout.open(getDataFolder().toPath());
            path = home.resolve("config/codex.yml");
            PublicLayout.installDefault(path, getResource("catalog.yml"));
            archive = new Archive(home.resolve("players/codex"), home.resolve("worlds"));
            loadCatalog();
            history = new HistoryStore(home.resolve("stories"), home.resolve("system/cache"));
            history.init(catalog, msg -> getLogger().warning(msg));
            lost = new LostStore(home.resolve("stories"));
            lost.init(catalog, msg -> getLogger().warning(msg));
            menu = new Menu(this);
            explore = new Explore(this);
            var manager = getServer().getPluginManager();
            manager.registerEvents(menu, this);
            manager.registerEvents(explore, this);
            for (var p : Bukkit.getOnlinePlayers()) explore.watch(p);
            getServer()
                    .getGlobalRegionScheduler()
                    .runAtFixedRate(this, t -> explore.refill(), 20, 20);
            getServer()
                    .getAsyncScheduler()
                    .runAtFixedRate(this, t -> save(), 5, 5, TimeUnit.SECONDS);
            registerCommand(
                    "rosilock",
                    (source, args) -> {
                        var sender = source.getSender();
                        String command = args.length == 0 ? "lock" : action(args[0]);
                        if (command.equals("status")) {
                            sender.sendMessage(admin(sender) ? status() : "需要图鉴管理权限。");
                            return;
                        }
                        if (!(sender instanceof Player player)) {
                            sender.sendMessage("rosilock status");
                            return;
                        }
                        boolean known =
                                Set.of("lock", "locate", "free", "target").contains(command);
                        String key =
                                String.join(
                                        " ",
                                        Arrays.copyOfRange(
                                                args,
                                                known && args.length != 0 ? 1 : 0,
                                                args.length));
                        player.getScheduler()
                                .run(
                                        this,
                                        t -> {
                                            if (!player.isOnline()) return;
                                            if (command.equals("target")) menu.receipt(player);
                                            else menu.lookup(player, key, command.equals("free"));
                                        },
                                        null);
                    });
            registerCommand(
                    "rosicodex",
                    List.of("codex", "rcodex"),
                    new BasicCommand() {
                        @Override
                        public boolean canUse(CommandSender s) {
                            return true;
                        }

                        @Override
                        public void execute(CommandSourceStack source, String[] args) {
                            var s = source.getSender();
                            String sub = args.length == 0 ? "home" : action(args[0]);
                            if (sub.equals("lost") && args.length > 1) {
                                if (args.length != 2
                                        || !(args[1].equalsIgnoreCase("reload")
                                                || args[1].equalsIgnoreCase("check"))) {
                                    s.sendMessage("/codex lost");
                                    return;
                                }
                                if (!admin(s)) {
                                    s.sendMessage("需要图鉴管理权限。");
                                    return;
                                }
                                boolean apply = args[1].equalsIgnoreCase("reload");
                                try {
                                    var book = lost.reload(catalog, apply);
                                    s.sendMessage(
                                            (apply ? "佚书已更新，请重新翻阅。" : "佚书校验通过，未应用。")
                                                    + "《"
                                                    + book.title()
                                                    + "》 · "
                                                    + book.pageCount()
                                                    + " 页 · 已接入 "
                                                    + book.live()
                                                    + " 组印记");
                                } catch (Exception ex) {
                                    s.sendMessage("未改动佚书。" + ex.getMessage());
                                }
                                return;
                            }
                            if (sub.equals("history")
                                    && args.length == 2
                                    && (args[1].equalsIgnoreCase("reload")
                                            || args[1].equalsIgnoreCase("check"))) {
                                if (!admin(s)) {
                                    s.sendMessage("需要图鉴管理权限。");
                                    return;
                                }
                                boolean apply = args[1].equalsIgnoreCase("reload");
                                try {
                                    var c = catalog;
                                    var next = history.reload(c, apply);
                                    var missing = next.missing(c);
                                    s.sendMessage(
                                            (apply ? "史册已重载，请重新打开书页。" : "史册校验通过，未应用。")
                                                    + next.title()
                                                    + " · 序章及七纪元"
                                                    + (missing.isEmpty()
                                                            ? ""
                                                            : " · 未收录地点 " + missing));
                                } catch (Exception ex) {
                                    s.sendMessage("史册校验失败，保留原版。" + ex.getMessage());
                                }
                                return;
                            }
                            if (sub.equals("preview")
                                    || sub.equals("ids")
                                    || sub.equals("status")
                                    || sub.equals("reload")) {
                                if (!admin(s)) {
                                    s.sendMessage("需要图鉴管理权限。");
                                    return;
                                }
                                if (sub.equals("ids")) {
                                    catalog.bindings.forEach(
                                            (id, old) -> s.sendMessage(id + " → " + old));
                                    catalog.entries.forEach(
                                            (id, e) -> s.sendMessage(id + " · " + e.name()));
                                    return;
                                }
                                if (sub.equals("preview")) {
                                    try {
                                        var candidate = readCandidate(Files.readString(path));
                                        var check = new Catalog(candidate);
                                        check.validateItems();
                                        s.sendMessage(
                                                "仅预览 · "
                                                        + check.entries.size()
                                                        + " 个条目 · 保留旧 ID "
                                                        + check.bindings);
                                    } catch (Exception ex) {
                                        s.sendMessage("预览失败 " + ex.getMessage());
                                    }
                                    return;
                                }
                                if (sub.equals("reload"))
                                    try {
                                        loadCatalog();
                                    } catch (Exception ex) {
                                        s.sendMessage("加载失败，保留原目录。" + ex.getMessage());
                                        return;
                                    }
                                s.sendMessage(status());
                                return;
                            }
                            if (!(s instanceof Player p)) {
                                s.sendMessage("控制台使用 rosicodex status 或 rosicodex reload");
                                return;
                            }
                            p.getScheduler()
                                    .run(
                                            RosiCodex.this,
                                            t -> {
                                                if (!p.isOnline()) return;
                                                if (args.length == 0 || sub.equals("home")) {
                                                    menu.index(p);
                                                    return;
                                                }
                                                if (sub.equals("help") || sub.equals("guide")) {
                                                    menu.guide(p);
                                                    return;
                                                }
                                                if (sub.equals("target")) {
                                                    menu.receipt(p);
                                                    return;
                                                }
                                                if (sub.equals("lock") || sub.equals("free")) {
                                                    String id =
                                                            String.join(
                                                                    " ",
                                                                    Arrays.copyOfRange(
                                                                            args, 1, args.length));
                                                    menu.lookup(p, id, sub.equals("free"));
                                                    return;
                                                }
                                                if (sub.equals("lost")) {
                                                    menu.lostBook(p);
                                                    return;
                                                }
                                                if (sub.equals("history")) {
                                                    if (args.length == 1) menu.history(p, -1);
                                                    else if (args.length == 2
                                                            && Chronicle.number(args[1]) >= 0)
                                                        menu.history(p, Chronicle.number(args[1]));
                                                    else
                                                        p.sendMessage("/codex history [0–7]，0 为序章");
                                                    return;
                                                }
                                                if (sub.equals("mark") || sub.equals("award")) {
                                                    manage(p, sub, args);
                                                    return;
                                                }
                                                Route dest;
                                                try {
                                                    dest = Route.parse(args);
                                                } catch (IllegalArgumentException ex) {
                                                    p.sendMessage(
                                                            "/codex history 或 /codex [places | boss"
                                                                + " | locate | stats] [overworld |"
                                                                + " end | nether | special]");
                                                    return;
                                                }
                                                menu.show(p, dest);
                                            },
                                            null);
                        }
                    });
            getLogger().info(status());
        } catch (Exception | LinkageError ex) {
            getLogger().log(Level.SEVERE, "启动失败，检查 config/codex.yml、版本及数据目录", ex);
            throw new IllegalStateException(ex);
        }
    }

    static String action(String raw) {
        return switch (raw.toLowerCase(Locale.ROOT)) {
            case "锁定", "寻迹" -> "lock";
            case "免费锁定" -> "free";
            case "教程" -> "guide";
            default -> raw.toLowerCase(Locale.ROOT);
        };
    }

    record Page(
            org.bukkit.plugin.Plugin owner,
            Material icon,
            String title,
            java.util.function.Consumer<Player> action) {}

    final Map<String, Page> pages = new java.util.concurrent.ConcurrentSkipListMap<>();

    /** One landing page per provider. Do all permission checks in the provider as well. */
    public synchronized AutoCloseable registerPageV1(
            org.bukkit.plugin.Plugin owner,
            Material icon,
            String label,
            java.util.function.Consumer<Player> action) {
        if (!isEnabled()
                || !owner.isEnabled()
                || !icon.isItem()
                || icon.isAir()
                || label.isBlank()
                || label.length() > 32) throw new IllegalArgumentException("Invalid menu entry");
        pages.values().removeIf(p -> !p.owner().isEnabled());
        if (pages.size() >= Route.CAPACITY && !pages.containsKey(owner.getName()))
            throw new IllegalStateException("Menu full");
        var page = new Page(owner, icon, label, Objects.requireNonNull(action));
        pages.put(owner.getName(), page);
        return () -> pages.remove(owner.getName(), page);
    }

    /** Versioned extension points. Callers need no access to our implementation classes. */
    public Set<String> capabilitiesV1() {
        return Set.of(
                "directoryV1",
                "registerPageV1",
                "openLookupV1",
                "listenPurchasesV1",
                "recordV1",
                "progressV1",
                "listenV1");
    }

    public Map<String, Map<String, String>> directoryV1() {
        var current = catalog;
        return current == null || !isEnabled() ? Map.of() : current.directory();
    }

    /**
     * Enqueue the standard player confirmation dialog. No coordinates, callback or automatic
     * payment.
     */
    public boolean openLookupV1(Player player, String id) {
        if (!isEnabled() || player == null || id == null || id.isBlank()) return false;
        var current = catalog;
        var entry = current == null ? null : current.structure(id);
        if (entry == null || entry.price().isEmpty()) return false;
        return player.getScheduler()
                        .run(
                                this,
                                task -> {
                                    if (isEnabled() && player.isOnline() && catalog == current)
                                        menu.lookup(player, entry.id(), false);
                                },
                                null)
                != null;
    }

    private final Map<org.bukkit.plugin.Plugin, java.util.function.Consumer<Map<String, String>>>
            purchases = new java.util.concurrent.ConcurrentHashMap<>();

    /** Success notifications are separate from unlocks. Only the buyer receives a location. */
    public AutoCloseable listenPurchasesV1(
            org.bukkit.plugin.Plugin owner, java.util.function.Consumer<Map<String, String>> sink) {
        if (!isEnabled() || !owner.isEnabled()) throw new IllegalStateException("Plugin disabled");
        purchases.put(owner, sink);
        return () -> purchases.remove(owner, sink);
    }

    void purchased(UUID buyer, String entry, long time) {
        if (!purchases.isEmpty())
            notifyListeners(
                    purchases,
                    Map.of(
                            "player",
                            buyer.toString(),
                            "entry",
                            entry,
                            "time",
                            Long.toString(time)));
    }

    private String readCandidate(String base) throws Exception {
        var options = Catalog.parse(base);
        if (options.containsKey("auto-sync") && !(options.get("auto-sync") instanceof Boolean))
            throw new IOException("auto-sync 需要 true 或 false");
        var external = JournalImport.local(home.resolve("stories"));
        var target = getServer().getPluginManager().getPlugin("RosiStructGPT");
        if (!Boolean.FALSE.equals(options.get("auto-sync"))
                && target != null
                && target.isEnabled()) {
            try {
                external.add((String) target.getClass().getMethod("codexJournalV1").invoke(target));
            } catch (NoSuchMethodException ignored) {
                getLogger().info("旧结构接口，跳过内容包同步");
            }
        }
        return JournalImport.combine(base, external);
    }

    private void loadCatalog() throws IOException {
        String base = Files.readString(path);
        Path saved = home.resolve("system/cache/journal-cache.yml");
        Catalog next;
        String combined;
        try {
            combined = readCandidate(base);
            next = new Catalog(combined);
            next.validateItems();
        } catch (Exception | LinkageError err) {
            if (catalog != null) throw new IOException(err.getMessage(), err);
            getLogger().log(Level.WARNING, "图鉴合并失败，尝试上次有效目录或手写目录", err);
            try {
                next = new Catalog(Files.readString(saved));
                next.validateItems();
            } catch (Exception missing) {
                next = new Catalog(base);
                next.validateItems();
            }
            combined = null;
        }
        if (combined != null) {
            Path tmp = Files.createTempFile(saved.getParent(), "journal-", ".tmp");
            try {
                Files.writeString(tmp, combined);
                Files.move(tmp, saved, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tmp);
            }
        }
        var link = new Bridge(this);
        link.connect(next);
        bridge = link;
        fallback = combined == null;
        catalog = next;
        if (explore != null) explore.reset();
    }

    static boolean admin(CommandSender s) {
        return s.isOp() || s.hasPermission("rosicodex.admin");
    }

    private String status() {
        var c = catalog;
        var groups =
                Arrays.stream(Section.values())
                        .map(
                                sec ->
                                        sec.title
                                                + " "
                                                + new Route(sec, Route.Tab.PLACES, 0)
                                                        .entries(c)
                                                        .size()
                                                + "/"
                                                + new Route(sec, Route.Tab.BOSS, 0)
                                                        .entries(c)
                                                        .size())
                        .collect(java.util.stream.Collectors.joining(" · "));
        return "RosiCodex "
                + getPluginMeta().getVersion()
                + " · 建筑 "
                + c.list(false).size()
                + " · 首领 "
                + c.list(true).size()
                + " · 寻迹核验探索记录及目标区块"
                + " · 已定价 "
                + c.list(false).stream().filter(e -> !e.price().isEmpty()).count()
                + " · 免费查询 "
                + FreeLookup.PERMISSION
                + " · 原版寻迹参数 "
                + c.locateRadius
                + " · 登记地点 "
                + archive.locations()
                + " · "
                + (c.linked ? "结构接口已连接 / Linked" : "独立模式 / Standalone")
                + " · 板块（建筑/首领） "
                + groups
                + " · 旧接口同步 / Legacy sync "
                + c.synced
                + " · "
                + (fallback ? "目录已回退" : "目录正常")
                + " · "
                + explore.stats()
                + " · "
                + history.status(c)
                + " · "
                + lost.status(c);
    }

    private void manage(Player p, String action, String[] args) {
        if (!admin(p)) {
            p.sendMessage("需要图鉴管理权限。");
            return;
        }
        if (action.equals("mark")) {
            var e = args.length < 2 ? null : catalog.entries.get(catalog.resolve(args[1]));
            if (e == null || e.boss() || args.length != 3 || !args[2].matches("[0-9]{1,2}")) {
                p.sendMessage("/codex mark <建筑ID> <半径1至64>");
                return;
            }
            int r = Integer.parseInt(args[2]);
            if (r < 1 || r > 64) {
                p.sendMessage("半径必须为 1 到 64。");
                return;
            }
            if (!catalog.location(e).accepts(p.getWorld().getEnvironment())) {
                p.sendMessage("维度与建筑配置不符，未登记。");
                return;
            }
            var l = p.getLocation();
            var spot =
                    Archive.Site.point(
                            p.getWorld().getUID(),
                            e.id(),
                            l.getBlockX(),
                            l.getBlockY(),
                            l.getBlockZ(),
                            r);
            p.sendMessage(
                    archive.add(spot)
                            ? "已将 " + e.name() + " 登记在 " + spot.coords() + "，不生成建筑。"
                            : "该地点已登记。");
            return;
        }
        var e = args.length == 3 ? catalog.entries.get(catalog.resolve(args[2])) : null;
        Player player = args.length == 3 ? Bukkit.getPlayerExact(args[1]) : null;
        if (e == null || player == null) {
            p.sendMessage("/codex award <在线玩家> <条目ID>");
            return;
        }
        var id = player.getUniqueId();
        synchronized (archive) {
            if (e.boss()) archive.win(id, e.id());
            else archive.explore(id, e.id(), System.currentTimeMillis());
        }
        if (!e.boss()) syncHistory(catalog, id);
        update(id, e.id());
        p.sendMessage("已补录 " + e.name() + "。");
        getLogger().info("图鉴补录 " + p.getName() + " -> " + id + " · " + e.id());
    }

    private final Map<org.bukkit.plugin.Plugin, java.util.function.Consumer<Map<String, String>>>
            listeners = new java.util.concurrent.ConcurrentHashMap<>();

    /** Call with a unique event within the sending plugin. No player or world access. */
    public boolean recordV1(
            UUID user, String source, String event, String action, String id, String instance) {
        if (!isEnabled()) return false;
        var c = catalog;
        var result = archive.record(c, user, source, event, action, c.resolve(id), instance);
        if (result.changed() && action.equals("visit")) syncHistory(c, user);
        dispatch(user, result.opened());
        return result.changed();
    }

    public Map<String, String> progressV1(UUID user, String id) {
        var c = catalog;
        id = c.resolve(id);
        if (!c.entries.containsKey(id)) return Map.of();
        synchronized (archive) {
            return Map.of(
                    "entry",
                    id,
                    "visits",
                    "" + archive.visits(user, id),
                    "kills",
                    "" + archive.kills(user, id),
                    "unlocked",
                    "" + c.progress.open(archive, user, id),
                    "first",
                    "" + archive.first(user, id));
        }
    }

    public AutoCloseable listenV1(
            org.bukkit.plugin.Plugin owner, java.util.function.Consumer<Map<String, String>> sink) {
        listeners.put(owner, sink);
        return () -> listeners.remove(owner, sink);
    }

    List<String> update(UUID user, String id) {
        var c = catalog;
        List<String> opened;
        synchronized (archive) {
            opened = c.progress.evaluate(archive, user, id);
        }
        if (id == null) syncHistory(c, user);
        dispatch(user, opened);
        return opened;
    }

    List<Chronicle.Chapter> syncHistory(Catalog c, UUID user) {
        var h = history == null ? null : history.get();
        return h == null ? List.of() : h.unlock(c, archive, user);
    }

    private void dispatch(UUID user, List<String> opened) {
        if (opened.isEmpty() || listeners.isEmpty()) return;
        for (String key : opened) {
            var event = Map.of("player", user.toString(), "entry", key);
            notifyListeners(listeners, event);
        }
    }

    private void notifyListeners(
            Map<org.bukkit.plugin.Plugin, java.util.function.Consumer<Map<String, String>>> channel,
            Map<String, String> event) {
        channel.forEach(
                (owner, sink) -> {
                    if (!owner.isEnabled()) {
                        channel.remove(owner, sink);
                        return;
                    }
                    try {
                        sink.accept(event);
                    } catch (RuntimeException | LinkageError | AssertionError err) {
                        getLogger().log(Level.WARNING, "图鉴监听器 " + owner.getName(), err);
                    }
                });
    }

    private void save() {
        try {
            if (archive != null) archive.flush();
        } catch (IOException ex) {
            getLogger().log(Level.SEVERE, "图鉴进度保存失败", ex);
        }
    }

    @Override
    public void onDisable() {
        listeners.clear();
        purchases.clear();
        pages.clear();
        save();
    }
}
