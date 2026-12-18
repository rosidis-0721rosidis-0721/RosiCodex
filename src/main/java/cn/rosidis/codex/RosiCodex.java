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
    private Explore explore;
    private Path path;
    private volatile boolean fallback;

    @Override
    public void onEnable() {
        try {
            var dir = getDataFolder().toPath();
            Files.createDirectories(dir);
            path = dir.resolve("catalog.yml");
            if (Files.notExists(path)) saveResource("catalog.yml", false);
            archive = new Archive(dir.resolve("data"));
            loadCatalog();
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
                            String sub =
                                    args.length == 0 ? "home" : args[0].toLowerCase(Locale.ROOT);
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
                                                if (sub.equals("mark") || sub.equals("award")) {
                                                    manage(p, sub, args);
                                                    return;
                                                }
                                                Route dest;
                                                try {
                                                    dest = Route.parse(args);
                                                } catch (IllegalArgumentException ex) {
                                                    p.sendMessage(
                                                            "/codex [places | boss | locate |"
                                                                    + " stats] [overworld | end |"
                                                                    + " nether | special]");
                                                    return;
                                                }
                                                menu.show(p, dest);
                                            },
                                            null);
                        }
                    });
            getLogger().info(status());
        } catch (Exception | LinkageError ex) {
            getLogger().log(Level.SEVERE, "启动失败，检查 catalog.yml、版本及数据目录", ex);
            throw new IllegalStateException(ex);
        }
    }

    private String readCandidate(String base) throws Exception {
        var options = Catalog.parse(base);
        if (options.containsKey("auto-sync") && !(options.get("auto-sync") instanceof Boolean))
            throw new IOException("auto-sync 需要 true 或 false");
        var external = JournalImport.local(path.getParent());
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
        Path saved = path.resolveSibling("journal-cache.yml");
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
            Path tmp = Files.createTempFile(path.getParent(), "journal-", ".tmp");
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

    private boolean admin(CommandSender s) {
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
                + explore.stats();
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
        dispatch(user, opened);
        return opened;
    }

    private void dispatch(UUID user, List<String> opened) {
        if (opened.isEmpty() || listeners.isEmpty()) return;
        for (String key : opened) {
            var event = Map.of("player", user.toString(), "entry", key);
            listeners.forEach(
                    (owner, sink) -> {
                        if (!owner.isEnabled()) {
                            listeners.remove(owner, sink);
                            return;
                        }
                        try {
                            sink.accept(event);
                        } catch (RuntimeException | LinkageError err) {
                            getLogger().log(Level.WARNING, "图鉴监听器 " + owner.getName(), err);
                        }
                    });
        }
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
        save();
    }
}
