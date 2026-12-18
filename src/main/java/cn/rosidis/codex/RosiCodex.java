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
                            if (sub.equals("status") || sub.equals("reload")) {
                                if (!admin(s)) {
                                    s.sendMessage("需要图鉴管理权限。");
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
                                                if (sub.equals("mark")
                                                        || sub.equals("award")
                                                        || sub.equals("ids")) {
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

    private void loadCatalog() throws IOException {
        var next = new Catalog(Files.readString(path));
        next.validateItems();
        var link = new Bridge(this);
        link.connect(next);
        bridge = link;
        catalog = next;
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
                + " · 地点 "
                + archive.locations()
                + " · "
                + (c.linked ? "已连接 / Linked" : "独立模式 / Standalone")
                + " · 自动同步 / Synced "
                + c.synced
                + " · 板块（建筑/首领） "
                + groups;
    }

    private void manage(Player p, String action, String[] args) {
        if (!admin(p)) {
            p.sendMessage("需要图鉴管理权限。");
            return;
        }
        if (action.equals("ids")) {
            for (var e : catalog.entries.values()) p.sendMessage(e.id() + " · " + e.name());
            return;
        }
        if (action.equals("mark")) {
            var e = args.length < 2 ? null : catalog.entries.get(args[1]);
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
        var e = args.length == 3 ? catalog.entries.get(args[2]) : null;
        Player player = args.length == 3 ? Bukkit.getPlayerExact(args[1]) : null;
        if (e == null || player == null) {
            p.sendMessage("/codex award <在线玩家> <条目ID>");
            return;
        }
        var id = player.getUniqueId();
        if (e.boss()) archive.win(id, e.id());
        else archive.explore(id, e.id(), System.currentTimeMillis());
        p.sendMessage("已补录 " + e.name() + "。");
        getLogger().info("图鉴补录 " + p.getName() + " -> " + id + " · " + e.id());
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
        save();
    }
}
