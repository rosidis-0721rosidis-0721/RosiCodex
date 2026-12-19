package cn.rosidis.codex;

import static cn.rosidis.codex.Archive.Site;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.*;
import org.bukkit.persistence.*;

import java.util.*;
import java.util.concurrent.*;
import java.util.logging.Level;

final class Explore implements Listener {
    private final RosiCodex app;
    private final ScanBudget budget = new ScanBudget();
    private final Map<Archive.Cell, Catalog> scanned = new ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.LongAdder
            calls = new java.util.concurrent.atomic.LongAdder(),
            hits = new java.util.concurrent.atomic.LongAdder(),
            deferred = new java.util.concurrent.atomic.LongAdder(),
            nanos = new java.util.concurrent.atomic.LongAdder();

    String stats() {
        long n = calls.sum();
        return "后台预算 "
                + app.catalog.scanBudget
                + "/20t · 实扫 "
                + n
                + " · 缓存命中 "
                + hits.sum()
                + " · 跳过 "
                + deferred.sum()
                + " · 平均 "
                + nanos.sum() / Math.max(1, n) / 1000
                + " μs";
    }

    void reset() {
        scanned.clear();
        refill();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void unload(ChunkUnloadEvent e) {
        Chunk c = e.getChunk();
        scanned.remove(new Archive.Cell(c.getWorld().getUID(), c.getX(), c.getZ()));
    }

    void refill() {
        budget.refill(app.catalog.scanBudget);
    }

    private final Archive book;
    private final Map<UUID, ScheduledTask> checks = new ConcurrentHashMap<>();
    private final Map<UUID, Target> deaths = new ConcurrentHashMap<>();
    private final Set<String> logged = ConcurrentHashMap.newKeySet();

    Explore(RosiCodex app) {
        this.app = app;
        book = app.archive;
        refill();
    }

    private record Target(Catalog.Entry entry, UUID group, int slot, int known) {}

    private static NamespacedKey key(String name) {
        return new NamespacedKey("rosicodex", name);
    }

    private void log(String key, Throwable failure) {
        if (logged.add(key)) app.getLogger().log(Level.WARNING, "图鉴识别失败 · " + key, failure);
    }

    void scan(Chunk c) {
        World world = c.getWorld();
        if (!Bukkit.isOwnedByCurrentRegion(world, c.getX(), c.getZ()) || !c.isLoaded()) return;
        Catalog snapshot = app.catalog;
        if (snapshot.byKey.isEmpty()) return;
        var key = new Archive.Cell(world.getUID(), c.getX(), c.getZ());
        if (scanned.get(key) == snapshot) {
            hits.increment();
            return;
        }
        long start = System.nanoTime();
        try {
            for (var s : c.getStructures()) {
                var entry = snapshot.byKey.get(s.getStructure().key().asString());
                if (entry == null || !snapshot.location(entry).accepts(world.getEnvironment()))
                    continue;
                var box = s.getBoundingBox();
                var site = Site.bounds(world.getUID(), entry.id(), box);
                book.add(site);
            }
            if (scanned.size() < 65536) scanned.put(key, snapshot);
        } catch (RuntimeException | LinkageError ex) {
            log("结构边界", ex);
        } finally {
            calls.increment();
            nanos.add(System.nanoTime() - start);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void loaded(ChunkLoadEvent e) {
        // Bound opportunistic scans during bulk pre-generation. A player's own chunk is still
        // checked on entry.
        if (app.catalog.byKey.isEmpty() || !budget.take()) {
            deferred.increment();
            return;
        }
        var c = e.getChunk();
        int x = c.getX(), z = c.getZ();
        World w = c.getWorld();
        app.getServer()
                .getRegionScheduler()
                .runDelayed(
                        app,
                        w,
                        x,
                        z,
                        t -> {
                            if (w.isChunkLoaded(x, z) && c.isLoaded()) scan(c);
                        },
                        2);
    }

    @EventHandler
    public void join(PlayerJoinEvent e) {
        watch(e.getPlayer());
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        var old = checks.remove(e.getPlayer().getUniqueId());
        if (old != null) old.cancel();
    }

    void watch(Player p) {
        UUID id = p.getUniqueId();
        var prev = checks.remove(id);
        if (prev != null) prev.cancel();
        var tick =
                new java.util.function.Consumer<ScheduledTask>() {
                    private Archive.Cell prior;
                    private Catalog version;
                    private Set<Site> inside = Set.of();

                    public void accept(ScheduledTask t) {
                        if (!p.isOnline()) {
                            t.cancel();
                            return;
                        }
                        try {
                            var l = p.getLocation();
                            int x = l.getBlockX(), y = l.getBlockY(), z = l.getBlockZ();
                            UUID w = l.getWorld().getUID();
                            var cell = new Archive.Cell(w, x >> 4, z >> 4);
                            if (!cell.equals(prior) || version != app.catalog) {
                                if (version != app.catalog) {
                                    inside = Set.of();
                                    app.update(id, null);
                                }
                                version = app.catalog;
                                scan(l.getChunk());
                                prior = cell;
                            }
                            if (!valid(p)) return;
                            Set<Site> current = new HashSet<>();
                            for (var s : book.local(w, x, z)) {
                                if (s.contains(x, y, z)) {
                                    current.add(s);
                                    if (!inside.contains(s))
                                        discover(p, app.catalog.entries.get(s.entry()), s);
                                }
                            }
                            inside = current;
                        } catch (RuntimeException | LinkageError ex) {
                            log("探索", ex);
                        }
                    }
                };
        var job = p.getScheduler().runAtFixedRate(app, tick, null, 10, 20);
        if (job != null) checks.put(id, job);
    }

    private boolean valid(Player p) {
        return !p.isDead()
                && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE);
    }

    private void discover(Player p, Catalog.Entry e) {
        discover(p, e, null);
    }

    private void discover(Player p, Catalog.Entry e, Site site) {
        var current = app.catalog;
        if (e == null
                || current.entries.get(e.id()) != e
                || e.boss()
                || !current.location(e).accepts(p.getWorld().getEnvironment())) return;
        UUID user = p.getUniqueId();
        boolean first;
        synchronized (book) {
            first = book.first(user, e.id()) == 0;
            if (!book.visit(
                    user,
                    e.id(),
                    site == null
                            ? ""
                            : site.world() + "/" + site.cx() + "/" + site.cy() + "/" + site.cz()))
                return;
        }
        var manuscript = app.lost.get();
        if (first
                && manuscript != null
                && manuscript.live() != 0
                && manuscript.appearsAt(current, e.id()))
            p.sendMessage(
                    Component.text(
                                    "《" + manuscript.title() + "》已恢复部分文字。 〈翻阅〉",
                                    NamedTextColor.LIGHT_PURPLE)
                            .clickEvent(
                                    net.kyori.adventure.text.event.ClickEvent.runCommand(
                                            LostBook.COMMAND)));
        var chapters = app.syncHistory(current, user);
        var opened = app.update(user, e.id());
        for (var chapter : chapters) {
            p.sendMessage(
                    Component.text(
                                    "史册 · 已复原"
                                            + Chronicle.NUMBERS.get(chapter.number())
                                            + "  〈阅读〉",
                                    NamedTextColor.AQUA)
                            .clickEvent(
                                    net.kyori.adventure.text.event.ClickEvent.runCommand(
                                            Chronicle.COMMAND + " " + chapter.number())));
        }
        for (var key : opened) {
            var page = current.entries.get(key);
            if (page != null && !page.secret().isBlank() && (!first || !key.equals(e.id())))
                p.sendMessage("✦ 已解锁隐藏故事 · " + page.name());
        }
        if (first)
            p.sendMessage(
                    Component.text(
                            "✦ 新的足迹 · " + e.name() + "   /codex 查看战利品", NamedTextColor.GOLD));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void chest(LootGenerateEvent e) {
        var c = app.catalog;
        var def = c.byChest.get(e.getLootTable().getKey().toString());
        if (def == null || e.isPlugin()) return;
        Location l = e.getLootContext().getLocation();
        if (l.getWorld() == null || !c.location(def).accepts(l.getWorld().getEnvironment())) return;
        book.used(l.getWorld().getUID(), l.getBlockX(), l.getBlockZ());
        if (!def.chests().isEmpty() && (def.keys().isEmpty() || !def.id().contains(":"))) {
            boolean known =
                    book.local(l.getWorld().getUID(), l.getBlockX(), l.getBlockZ()).stream()
                            .anyMatch(
                                    s ->
                                            s.entry().equals(def.id())
                                                    && s.contains(
                                                            l.getBlockX(),
                                                            l.getBlockY(),
                                                            l.getBlockZ()));
            if (!known)
                book.add(
                        Site.point(
                                l.getWorld().getUID(),
                                def.id(),
                                l.getBlockX(),
                                l.getBlockY(),
                                l.getBlockZ(),
                                4));
        }
        if (e.getEntity() instanceof Player p
                && Bukkit.isOwnedByCurrentRegion(p)
                && valid(p)
                && p.getWorld() == l.getWorld()
                && p.getLocation().distanceSquared(l) <= 64) discover(p, def);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void open(PlayerInteractEvent e) {
        if (e.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK
                || e.getClickedBlock() == null
                || !valid(e.getPlayer())) return;
        var b = e.getClickedBlock();
        if (b.getType() != Material.CHEST && b.getType() != Material.BARREL) return;
        if (b.getState() instanceof org.bukkit.loot.Lootable container
                && container.getLootTable() != null) {
            var def = app.catalog.byChest.get(container.getLootTable().getKey().toString());
            if (def != null) {
                book.used(b.getWorld().getUID(), b.getX(), b.getZ());
                discover(e.getPlayer(), def);
            }
        }
    }

    Target identify(LivingEntity mob) {
        var c = app.catalog;
        var l = mob.getLocation();
        String detector = "";
        var info = app.bridge.boss(mob);
        if (info.containsKey("detect")) detector = info.get("detect");
        var d = mob.getPersistentDataContainer();
        if (detector.isEmpty())
            for (String tag : mob.getScoreboardTags())
                if (c.byDetector.containsKey("tag:" + tag)) {
                    detector = "tag:" + tag;
                    break;
                }
        if (detector.isEmpty() && mob instanceof Mob m && m.getLootTable() != null)
            detector = "loot:" + m.getLootTable().getKey().toString();
        var def = c.byDetector.get(detector);
        if (def == null || !c.location(def).accepts(l.getWorld().getEnvironment())) return null;
        if (def.members() == 1) return new Target(def, null, 0, 0);
        String group = info.getOrDefault("group", d.get(key("group"), PersistentDataType.STRING));
        String slot =
                info.getOrDefault(
                        "slot",
                        Integer.toString(
                                d.getOrDefault(key("slot"), PersistentDataType.INTEGER, -1)));
        if (group == null) return null;
        return new Target(def, UUID.fromString(group), Integer.parseInt(slot), 0);
    }

    // Capture the actor while the structure plugin still owns it. Only count a confirmed death.
    @EventHandler(priority = EventPriority.LOWEST)
    public void capture(EntityDeathEvent e) {
        try {
            var mob = e.getEntity();
            if (!(mob instanceof Mob)
                    && !(mob instanceof Mannequin)
                    && mob.getScoreboardTags().isEmpty()) return;
            Target t = identify(mob);
            if (t != null) deaths.put(mob.getUniqueId(), t);
        } catch (RuntimeException | LinkageError ex) {
            log("首领", ex);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void death(EntityDeathEvent e) {
        Target target = deaths.remove(e.getEntity().getUniqueId());
        if (target == null || e.isCancelled()) return;
        var def = target.entry();
        var at = e.getEntity().getLocation();
        book.used(e.getEntity().getWorld().getUID(), at.getBlockX(), at.getBlockZ());
        if (target.group() != null
                && !book.lastMember(target.group(), target.slot(), def.members(), target.known()))
            return;
        if (!(e.getDamageSource().getCausingEntity() instanceof Player killer)) return;
        Entity direct = e.getDamageSource().getDirectEntity();
        if (!(direct instanceof Projectile)
                && (!(direct instanceof Player p) || !p.getUniqueId().equals(killer.getUniqueId())))
            return;
        UUID id = killer.getUniqueId();
        int count;
        synchronized (book) {
            count = book.win(id, def.id());
        }
        var unlocked = app.update(id, def.id());
        killer.getScheduler()
                .run(
                        app,
                        t -> {
                            if (!killer.isOnline()) return;
                            for (String key : unlocked) {
                                var page = app.catalog.entries.get(key);
                                if (page != null
                                        && !key.equals(def.id())
                                        && !page.secret().isBlank())
                                    killer.sendMessage("✦ 已解锁隐藏故事 · " + page.name());
                            }
                            killer.sendMessage(
                                    Component.text(
                                            "✦ "
                                                    + def.name()
                                                    + " · 击败 "
                                                    + count
                                                    + " 次"
                                                    + (unlocked.contains(def.id())
                                                                    && !def.secret().isBlank()
                                                            ? " · 已解锁隐藏故事"
                                                            : "")
                                                    + "   /codex",
                                            NamedTextColor.LIGHT_PURPLE));
                        },
                        null);
    }
}
