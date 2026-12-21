package cn.rosidis.codex;

import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

/** Read-only admin search. No payment callback, eligibility filter, or write to the journal. */
final class FreeLookup {
    static final String PERMISSION = "rosicodex.lock.free";
    static final String DENIED = "免费查询需要单独授权。";
    private final RosiCodex app;
    private final AtomicBoolean busy = new AtomicBoolean();
    private final Map<UUID, Long> next = new ConcurrentHashMap<>();

    FreeLookup(RosiCodex app) {
        this.app = app;
    }

    static boolean allowed(CommandSender user) {
        return RosiCodex.admin(user) || user.hasPermission(PERMISSION);
    }

    static Archive.Site closer(
            NativeSearch.Origin origin, String entry, Archive.Site best, Archive.Site candidate) {
        if (candidate == null
                || !origin.world().equals(candidate.world())
                || !entry.equals(candidate.entry())) return best;
        return best == null
                        || candidate.distance(origin.x(), origin.z())
                                < best.distance(origin.x(), origin.z())
                ? candidate
                : best;
    }

    void find(Player p, Catalog version, Catalog.Entry entry) {
        if (!allowed(p)) {
            p.sendMessage(DENIED);
            return;
        }
        World world = p.getWorld();
        if (version != app.catalog
                || entry.boss()
                || version.entries.get(entry.id()) != entry
                || !version.location(entry).accepts(world.getEnvironment())) {
            p.sendMessage("目录已变化或当前维度不符。");
            return;
        }
        int radius = Math.min(32, version.locateRadius);
        var keys = radius == 0 ? List.<String>of() : entry.keys().stream().distinct().toList();
        if (keys.size() > NativeSearch.MAX_KEYS) {
            p.sendMessage("结构键过多，请拆分条目后再查。");
            return;
        }
        long now = System.currentTimeMillis();
        UUID player = p.getUniqueId();
        Location start = p.getLocation();
        var origin = new NativeSearch.Origin(world.getUID(), start.getBlockX(), start.getBlockZ());
        if (next.getOrDefault(player, 0L) > now || !busy.compareAndSet(false, true)) {
            p.sendMessage("管理查询繁忙，请稍后再试。");
            return;
        }
        next.entrySet().removeIf(e -> e.getValue() <= now);
        next.put(player, now + 2000);
        class Job {
            final AtomicBoolean ended = new AtomicBoolean();
            final Iterator<String> remaining = keys.iterator();
            Archive.Site best;

            boolean valid() {
                return !ended.get()
                        && app.isEnabled()
                        && p.isOnline()
                        && allowed(p)
                        && world == p.getWorld()
                        && app.catalog == version
                        && System.currentTimeMillis() - now < 20000;
            }

            void end() {
                if (ended.compareAndSet(false, true)) busy.set(false);
            }

            void run() {
                boolean scheduled = false;
                try {
                    if (!valid()) return;
                    if (remaining.hasNext()) {
                        var id = NamespacedKey.fromString(remaining.next());
                        var type = id == null ? null : Registry.STRUCTURE.get(id);
                        if (type != null) {
                            var result =
                                    world.locateNearestStructure(
                                            start.clone(), type, radius, false);
                            if (result != null && type.equals(result.getStructure())) {
                                var loc = result.getLocation();
                                if (loc.getWorld() == world
                                        && world.getWorldBorder().isInside(loc)) {
                                    var site =
                                            Archive.Site.point(
                                                    world.getUID(),
                                                    entry.id(),
                                                    loc.getBlockX(),
                                                    loc.getBlockY(),
                                                    loc.getBlockZ(),
                                                    0);
                                    best = closer(origin, entry.id(), best, site);
                                }
                            }
                        }
                        if (remaining.hasNext()) {
                            scheduled =
                                    p.getScheduler().runDelayed(app, t -> run(), this::end, 3)
                                            != null;
                            return;
                        }
                    }
                    if (!valid()) return;
                    if (best == null || !NativeSearch.insideBorder(world, best)) {
                        p.sendMessage("本世界未找到匹配的建筑。");
                        return;
                    }
                    p.sendMessage(
                            "免费查询 · "
                                    + entry.name()
                                    + " · "
                                    + world.getName()
                                    + " · X "
                                    + best.cx()
                                    + "  Z "
                                    + best.cz());
                    p.sendMessage("可能包含旧址及已售地点。本次未扣费、未登记售出。");
                } catch (RuntimeException | LinkageError err) {
                    app.getLogger().log(Level.WARNING, "管理查询失败 · " + entry.id(), err);
                    if (p.isOnline()) p.sendMessage("查询失败，请检查结构注册。");
                } finally {
                    if (!scheduled) end();
                }
            }
        }
        Job job = new Job();
        try {
            job.best =
                    app.archive.nearestInside(
                            origin.world(),
                            entry.id(),
                            origin.x(),
                            origin.z(),
                            s -> NativeSearch.insideBorder(world, s));
            job.run();
        } catch (RuntimeException | LinkageError ex) {
            job.end();
            throw ex;
        }
    }
}
