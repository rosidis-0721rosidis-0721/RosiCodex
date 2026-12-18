package cn.rosidis.codex;

import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * All calls into the world's structure locator are made on the player's entity scheduler. A
 * predicted location is never inserted in the discovery database.
 */
final class NativeSearch {
    private final RosiCodex app;
    private final AtomicBoolean occupied = new AtomicBoolean();
    private final AtomicLong lastFailure = new AtomicLong();
    private final ConcurrentMap<UUID, Long> attempts = new ConcurrentHashMap<>();

    NativeSearch(RosiCodex app) {
        this.app = app;
    }

    record Origin(UUID world, int x, int z) {
        boolean matches(UUID uid, int px, int pz) {
            return world.equals(uid) && x == px && z == pz;
        }

        boolean matches(Location loc) {
            return matches(loc.getWorld().getUID(), loc.getBlockX(), loc.getBlockZ());
        }
    }

    record Offer(Origin origin, Archive.Site target, boolean nativePoint) {
        boolean validAt(UUID world, int x, int z) {
            return origin.matches(world, x, z);
        }

        long blocks() {
            return Math.round(Math.sqrt(target.distance(origin.x, origin.z)));
        }

        boolean atTarget() {
            return target.distance(origin.x, origin.z) == 0;
        }

        String coordinates() {
            return nativePoint ? "X " + target.cx() + "  Z " + target.cz() : target.coords();
        }
    }

    static Offer closest(
            Origin origin,
            String entry,
            List<Archive.Site> predictions,
            Archive.Site saved,
            boolean custom) {
        Offer best = null;
        double min = Double.POSITIVE_INFINITY;
        for (var site : predictions) {
            if (!site.world().equals(origin.world) || !site.entry().equals(entry)) continue;
            double d = site.distance(origin.x, origin.z);
            if (d < min) {
                best = new Offer(origin, site, true);
                min = d;
            }
        }
        // No silent fallback to a distant archive entry when vanilla returns no match.
        if ((custom || best != null)
                && saved != null
                && saved.world().equals(origin.world)
                && saved.entry().equals(entry)
                && saved.distance(origin.x, origin.z) <= min)
            best = new Offer(origin, saved, false);
        return best;
    }

    boolean inside(Player p, Catalog.Entry e) {
        var l = p.getLocation();
        int x = l.getBlockX(), y = l.getBlockY(), z = l.getBlockZ();
        for (var s : app.archive.local(l.getWorld().getUID(), x, z))
            if (s.entry().equals(e.id()) && s.contains(x, y, z)) return true;
        return false;
    }

    void begin(Player p, Catalog.Entry entry, Consumer<Offer> quote) {
        if (inside(p, entry)) {
            p.sendMessage("你已在这类遗迹内，未扣费。");
            return;
        }
        var at = p.getLocation();
        var origin = new Origin(at.getWorld().getUID(), at.getBlockX(), at.getBlockZ());
        List<String> keys =
                app.catalog.locateRadius == 0
                        ? List.of()
                        : entry.keys().stream().distinct().toList();
        long now = System.currentTimeMillis();
        if (attempts.getOrDefault(p.getUniqueId(), 0L) > now) {
            p.sendMessage("请稍后再寻迹，未扣费。");
            return;
        }
        if (!occupied.compareAndSet(false, true)) {
            p.sendMessage("另一项寻迹正在进行，请稍后重试，未扣费。");
            return;
        }
        attempts.entrySet().removeIf(it -> it.getValue() <= now);
        attempts.put(p.getUniqueId(), now + 5000);
        var version = app.catalog;
        p.sendMessage(keys.isEmpty() ? "正在检索手动登记的地点……" : "正在从脚下寻迹，包含未探索区域。请暂时站在原地。");
        class Job {
            final List<Archive.Site> hits = new ArrayList<>();
            int next;

            void schedule() {
                if (p.getScheduler().runDelayed(app, t -> step(), () -> occupied.set(false), 2)
                        == null) occupied.set(false);
            }

            void step() {
                boolean pending = false;
                try {
                    if (!p.isOnline()) return;
                    if (app.catalog != version
                            || !origin.matches(p.getLocation())
                            || System.currentTimeMillis() - now > 30000) {
                        p.sendMessage("位置或配置已变化，或寻迹超时，未扣费。");
                        return;
                    }
                    if (p.getOpenInventory().getTopInventory().getType() != InventoryType.CRAFTING)
                        return;
                    if (next < keys.size()) {
                        var id = NamespacedKey.fromString(keys.get(next++));
                        var type = id == null ? null : Registry.STRUCTURE.get(id);
                        if (type != null) {
                            // false includes both previously explored and unexplored structures.
                            var result =
                                    at.getWorld()
                                            .locateNearestStructure(
                                                    at.clone(), type, version.locateRadius, false);
                            if (result != null
                                    && result.getStructure()
                                            .key()
                                            .asString()
                                            .equals(id.toString())) {
                                var l = result.getLocation();
                                if (l.getWorld() != null
                                        && origin.world.equals(l.getWorld().getUID())
                                        && at.getWorld().getWorldBorder().isInside(l))
                                    hits.add(
                                            Archive.Site.point(
                                                    origin.world,
                                                    entry.id(),
                                                    l.getBlockX(),
                                                    l.getBlockY(),
                                                    l.getBlockZ(),
                                                    0));
                            }
                        }
                    }
                    if (next < keys.size()) {
                        schedule();
                        pending = true;
                        return;
                    }
                    if (!origin.matches(p.getLocation())
                            || app.catalog != version
                            || System.currentTimeMillis() - now > 30000) {
                        p.sendMessage("寻迹已失效，未扣费。");
                        return;
                    }
                    var known = app.archive.nearest(origin.world, entry.id(), origin.x, origin.z);
                    if (known != null
                            && !at.getWorld()
                                    .getWorldBorder()
                                    .isInside(
                                            new Location(
                                                    at.getWorld(),
                                                    known.cx() + .5,
                                                    known.cy(),
                                                    known.cz() + .5))) known = null;
                    var offer = closest(origin, entry.id(), hits, known, keys.isEmpty());
                    if (offer == null) {
                        p.sendMessage("本次搜索未找到该遗迹，未扣费。");
                        return;
                    }
                    if (offer.atTarget() || inside(p, entry)) {
                        p.sendMessage("你已在这处遗迹附近，未扣费。");
                        return;
                    }
                    quote.accept(offer);
                } catch (RuntimeException | LinkageError ex) {
                    long last = lastFailure.get(), stamp = System.currentTimeMillis();
                    if (stamp - last > 30000 && lastFailure.compareAndSet(last, stamp))
                        app.getLogger().log(Level.WARNING, "原版寻迹失败 · " + entry.id() + "，未扣费", ex);
                    p.sendMessage("核心未能完成寻迹，未扣费。");
                } finally {
                    if (!pending) occupied.set(false);
                }
            }
        }
        try {
            new Job().schedule();
        } catch (RuntimeException ex) {
            occupied.set(false);
            throw ex;
        }
    }
}
