package cn.rosidis.codex;

import org.bukkit.util.BoundingBox;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** No Bukkit objects live in the journal. Snapshots are written by one background writer. */
final class Archive {
    record Site(UUID world, String entry, int x, int y, int z, int highX, int highY, int highZ) {
        static Site bounds(UUID w, String entry, BoundingBox box) {
            return new Site(
                    w,
                    entry,
                    (int) Math.floor(box.getMinX()),
                    (int) Math.floor(box.getMinY()),
                    (int) Math.floor(box.getMinZ()),
                    (int) Math.floor(box.getMaxX()),
                    (int) Math.floor(box.getMaxY()),
                    (int) Math.floor(box.getMaxZ()));
        }

        static Site point(UUID world, String entry, int x, int y, int z, int r) {
            return new Site(world, entry, x - r, y - r, z - r, x + r, y + r, z + r);
        }

        int cx() {
            return x + (highX - x) / 2;
        }

        int cz() {
            return z + (highZ - z) / 2;
        }

        int cy() {
            return y + (highY - y) / 2;
        }

        String coords() {
            return cx() + " " + cy() + " " + cz();
        }

        double distance(int px, int pz) {
            double dx = cx() - px, dz = cz() - pz;
            return dx * dx + dz * dz;
        }

        boolean contains(int a, int b, int c) {
            return x <= a && a <= highX && z <= c && c <= highZ && y <= b && b <= highY;
        }

        String serialize() {
            return world + " " + entry + " " + x + " " + y + " " + z + " " + highX + " " + highY
                    + " " + highZ;
        }

        static Site read(String line) {
            var f = line.split(" ");
            if (f.length != 8) throw new IllegalArgumentException("坐标文件格式错误");
            return new Site(
                    UUID.fromString(f[0]),
                    f[1],
                    Integer.parseInt(f[2]),
                    Integer.parseInt(f[3]),
                    Integer.parseInt(f[4]),
                    Integer.parseInt(f[5]),
                    Integer.parseInt(f[6]),
                    Integer.parseInt(f[7]));
        }
    }

    record Cell(UUID world, int x, int z) {}

    private final ConcurrentMap<Cell, Set<Site>> cells = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Set<Site>> byEntry = new ConcurrentHashMap<>();
    private final Set<Site> sites = ConcurrentHashMap.newKeySet();
    private final ConcurrentMap<String, String> state = new ConcurrentHashMap<>();
    private final Path data, index;
    final FreshSites freshness = new FreshSites();
    private final AtomicBoolean changed = new AtomicBoolean(), geo = new AtomicBoolean();

    Archive(Path home) throws IOException {
        this(home, home);
    }

    Archive(Path playerDir, Path worldDir) throws IOException {
        data = Files.createDirectories(playerDir).resolve("progress.properties");
        index = Files.createDirectories(worldDir).resolve("locations.txt");
        if (Files.exists(data)) {
            var p = new Properties();
            try (var r = Files.newBufferedReader(data)) {
                p.load(r);
            }
            p.forEach((k, v) -> {
                    state.put(k.toString(), v.toString());
                    freshness.restore(k.toString());
                });
        }
        if (Files.exists(index))
            try (var lines = Files.lines(index)) {
                lines.filter(l -> !l.isBlank() && !l.startsWith("#"))
                        .map(Site::read)
                        .forEach(this::add);
            }
        geo.set(false);
    }

    boolean add(Site s) {
        if (s.highX < s.x
                || s.highZ < s.z
                || s.highY < s.y
                || (long) s.highX - s.x > 1024
                || (long) s.highZ - s.z > 1024) return false;
        if (!sites.add(s)) return false;
        byEntry.computeIfAbsent(s.entry, k -> ConcurrentHashMap.newKeySet()).add(s);
        for (int x = s.x >> 4; x <= s.highX >> 4; x++)
            for (int z = s.z >> 4; z <= s.highZ >> 4; z++)
                cells.computeIfAbsent(new Cell(s.world, x, z), k -> ConcurrentHashMap.newKeySet())
                        .add(s);
        geo.set(true);
        return true;
    }

    Set<Site> local(UUID world, int x, int z) {
        return cells.getOrDefault(new Cell(world, x >> 4, z >> 4), Set.of());
    }

    int locations() {
        return sites.size();
    }

    Site nearest(UUID world, String entry, int x, int z) {
        return nearestInside(world, entry, x, z, ignored -> true);
    }

    Site nearestInside(
            UUID world, String entry, int x, int z, java.util.function.Predicate<Site> inside) {
        Site best = null;
        double min = Double.POSITIVE_INFINITY;
        for (var s : byEntry.getOrDefault(entry, Set.of())) {
            if (!s.world.equals(world)) continue;
            double d = s.distance(x, z);
            if (d < min && inside.test(s)) {
                min = d;
                best = s;
            }
        }
        return best;
    }

    List<Site> registered(UUID world,String entry,int x,int z) {
        return byEntry.getOrDefault(entry,Set.of()).stream().filter(s -> s.world.equals(world))
                .sorted(Comparator.comparingDouble(s -> s.distance(x,z))).toList();
    }

    boolean registered(Site site) {
        return sites.contains(site);
    }

    long first(UUID user, String entry) {
        return Long.parseLong(state.getOrDefault(user + ".visit." + entry, "0"));
    }

    int kills(UUID user, String entry) {
        return Integer.parseInt(state.getOrDefault(user + ".kill." + entry, "0"));
    }

    boolean unlocked(UUID user, String id) {
        return state.containsKey(user + ".open." + id);
    }

    private boolean mark(String key) {
        if (state.putIfAbsent(key, "1") != null) return false;
        changed.set(true);
        return true;
    }

    boolean hasEra(UUID user, int era) {
        return state.containsKey(user + ".history." + era);
    }

    boolean openEra(UUID user, int era) {
        if (era < 1 || era > 6) throw new IllegalArgumentException("无效的旧纪元编号");
        return mark(user + ".history." + era);
    }

    boolean unlock(UUID user, String id) {
        return mark(user + ".open." + id);
    }

    int visits(UUID user, String id) {
        return Math.max(
                first(user, id) == 0 ? 0 : 1,
                Integer.parseInt(state.getOrDefault(user + ".places." + id, "0")));
    }

    synchronized boolean visit(UUID user, String id, String location) {
        if(!location.isEmpty()) freshness.restore(user + ".site." + id + "." + location);
        boolean fresh = explore(user, id, System.currentTimeMillis());
        if (location.isEmpty() || !mark(user + ".site." + id + "." + location)) return fresh;
        state.merge(
                user + ".places." + id, "1", (a, b) -> Integer.toString(Integer.parseInt(a) + 1));
        changed.set(true);
        return true;
    }

    record Change(boolean changed, List<String> opened) {}

    Change record(
            Catalog c,
            UUID user,
            String source,
            String event,
            String action,
            String id,
            String location) {
        Objects.requireNonNull(user);
        var e = c.entries.get(id);
        if (e == null
                || !(e.boss() ? "kill" : "visit").equals(action)
                || !source.matches("[a-zA-Z0-9_-]{1,64}")
                || !event.matches("[a-zA-Z0-9_:.+/-]{1,120}")
                || !location.matches("[a-zA-Z0-9_:.+/-]{0,160}")
                || (!e.boss() && location.isEmpty()))
            throw new IllegalArgumentException("事件参数或条目无效");
        synchronized (this) {
            if (!mark(user + ".event." + source + "." + event)) return new Change(false, List.of());
            if (e.boss()) win(user, id);
            else if (!visit(user, id, source + "/" + location)) return new Change(false, List.of());
            return new Change(true, c.progress.evaluate(this, user, id));
        }
    }

    long last(UUID user) {
        return Long.parseLong(state.getOrDefault(user + ".paid", "0"));
    }

    void paid(UUID user, long time) {
        state.put(user + ".paid", Long.toString(time));
        changed.set(true);
    }

    synchronized void used(UUID world,int x,int z) {
        freshness.loaded(world,x >> 4,z >> 4);
        mark(FreshSites.USED + world + "/" + (x & -64) + "/" + (z & -64));
    }

    // Written under the same monitor as the sale and the cooldown. Legacy sales have no receipt.
    synchronized Optional<Site> receipt(UUID user) {
        String value = state.get(user + ".receipt");
        if (value == null) return Optional.empty();
        try {
            return Optional.of(Site.read(value));
        } catch (IllegalArgumentException bad) {
            return Optional.empty();
        }
    }

    enum Checkout { SOLD, UNAVAILABLE, INSUFFICIENT }

    synchronized Checkout sell(Site site,UUID user,long time,long cooldown,
                                java.util.function.BooleanSupplier payment) {
        if(!freshness.clear(site) || time-last(user)<cooldown) return Checkout.UNAVAILABLE;
        if(!payment.getAsBoolean()) return Checkout.INSUFFICIENT;
        freshness.sold(site);
        mark(FreshSites.SOLD+FreshSites.key(site));
        state.put(user + ".receipt", site.serialize());
        paid(user,time);
        return Checkout.SOLD;
    }

    boolean explore(UUID user, String entry, long now) {
        if (state.putIfAbsent(user + ".visit." + entry, Long.toString(now)) != null) return false;
        changed.set(true);
        return true;
    }

    int win(UUID user, String boss) {
        String value =
                state.merge(
                        user + ".kill." + boss,
                        "1",
                        (a, b) -> Integer.toString(Integer.parseInt(a) + 1));
        changed.set(true);
        return Integer.parseInt(value);
    }

    synchronized boolean lastMember(UUID group, int member, int size, int known) {
        if (member < 0 || member >= size || size < 1 || size > 24) return false;
        String key = "group." + group;
        int old = Integer.parseInt(state.getOrDefault(key, "0")), full = (1 << size) - 1;
        if ((old & (1 << member)) != 0) return false;
        int mask = (old | known | 1 << member) & full;
        state.put(key, Integer.toString(mask));
        changed.set(true);
        return mask == full;
    }

    private static void write(Path to, String content) throws IOException {
        var tmp = Files.createTempFile(to.getParent(), ".codex-", ".tmp");
        try {
            Files.writeString(tmp, content, StandardCharsets.UTF_8);
            try {
                Files.move(
                        tmp,
                        to,
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp, to, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private final Object writer = new Object();

    void flush() throws IOException {
        synchronized (writer) {
            snapshot();
        }
    }

    private void snapshot() throws IOException {
        if (changed.getAndSet(false))
            try {
                var props = new Properties();
                synchronized (this) {
                    props.putAll(state);
                }
                var buffer = new StringWriter();
                props.store(buffer, "RosiCodex");
                write(data, buffer.toString());
            } catch (IOException ex) {
                changed.set(true);
                throw ex;
            }
        if (geo.getAndSet(false))
            try {
                StringBuilder b = new StringBuilder();
                for (var s : sites) b.append(s.serialize()).append('\n');
                write(index, b.toString());
            } catch (IOException ex) {
                geo.set(true);
                throw ex;
            }
    }
}
