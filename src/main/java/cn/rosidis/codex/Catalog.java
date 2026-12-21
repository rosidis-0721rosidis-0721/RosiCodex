package cn.rosidis.codex;

import org.bukkit.Material;
import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.util.*;

final class Catalog {
    record Entry(
            String id,
            String name,
            Material icon,
            String parent,
            String where,
            String rules,
            String story,
            String loot,
            String secret,
            List<String> keys,
            List<String> chests,
            Map<Material, Integer> price,
            String detect,
            int members) {
        boolean boss() {
            return !parent.isEmpty();
        }
    }

    final String title;
    final int cooldown, locateRadius;
    final Map<String, Integer> spacingByKey = new HashMap<>();
    final Map<String, Entry> entries = new LinkedHashMap<>(),
            byKey = new HashMap<>(),
            byChest = new HashMap<>(),
            byDetector = new HashMap<>();

    private final Map<String, Section.Placement> directory = new HashMap<>();

    Section.Placement location(Entry entry) {
        return Objects.requireNonNull(directory.get(entry.id()));
    }

    final boolean autoSync;
    int synced;
    final Progress progress;
    final int scanBudget;
    final Map<String, String> bindings = new LinkedHashMap<>();

    String resolve(String key) {
        return bindings.getOrDefault(key, key);
    }

    Entry structure(String input) {
        String token = input.strip();
        String key = token.toLowerCase(Locale.ROOT);
        Entry exact = entries.get(resolve(key));
        if (exact == null) exact = byKey.get(key);
        if (exact != null) return exact.boss() ? null : exact;
        var matches =
                entries.values().stream()
                        .filter(e -> !e.boss() && e.name().equalsIgnoreCase(token))
                        .limit(2)
                        .toList();
        if (!matches.isEmpty()) return matches.size() == 1 ? matches.getFirst() : null;
        if (token.isBlank() || key.contains(":")) return null;
        var aliases =
                entries.values().stream()
                        .filter(
                                e ->
                                        !e.boss()
                                                && (e.id().endsWith(":" + key)
                                                        || e.name()
                                                                .split(" · ", 2)[0]
                                                                .equalsIgnoreCase(token)
                                                        || e.keys().stream()
                                                                .anyMatch(
                                                                        k ->
                                                                                k.endsWith(
                                                                                        ":"
                                                                                                + key))))
                        .limit(2)
                        .toList();
        return aliases.size() == 1 ? aliases.getFirst() : null;
    }

    Map<String, Map<String, String>> directory() {
        var result = new LinkedHashMap<String, Map<String, String>>();
        entries.forEach(
                (id, e) ->
                        result.put(
                                id,
                                Map.of(
                                        "name",
                                        e.name(),
                                        "kind",
                                        e.boss() ? "boss" : "structure",
                                        "parent",
                                        e.parent(),
                                        "section",
                                        location(e).section().token(),
                                        "lookup",
                                        Boolean.toString(!e.boss() && !e.price().isEmpty()),
                                        "keys",
                                        String.join(",", e.keys()),
                                        "chests",
                                        String.join(",", e.chests()))));
        return Collections.unmodifiableMap(result);
    }

    boolean linked;

    static Map<?, ?> parse(String file) {
        var opts = new LoaderOptions();
        opts.setAllowDuplicateKeys(false);
        opts.setMaxAliasesForCollections(0);
        Object value = new Yaml(new SafeConstructor(opts)).load(file);
        if (value instanceof Map<?, ?> m) return m;
        throw new IllegalArgumentException("配置需要键值表");
    }

    static String str(Map<?, ?> m, String k) {
        Object value = m.get(k);
        if (value == null) return "";
        if (!(value instanceof String s) || s.length() > 1600)
            throw new IllegalArgumentException(k + " 需要文本");
        return s.trim();
    }

    static int number(Map<?, ?> m, String key, int fallback, int low, int high) {
        if (!m.containsKey(key)) return fallback;
        if (m.get(key) instanceof Integer i && i >= low && i <= high) return i;
        throw new IllegalArgumentException(key + " 取值范围 " + low + "~" + high);
    }

    static List<String> ids(Map<?, ?> m, String key) {
        if (m.get(key) == null) return List.of();
        List<String> result = new ArrayList<>();
        for (Object obj : (List<?>) m.get(key)) {
            String s = obj.toString();
            require(s.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"), "无效资源 ID " + s);
            result.add(s);
        }
        return List.copyOf(result);
    }

    static void require(boolean ok, String why) {
        if (!ok) throw new IllegalArgumentException(why);
    }

    static void insert(Map<String, Entry> target, String id, Entry e) {
        require(target.putIfAbsent(id, e) == null, "重复条目 " + id);
    }

    Catalog(String file) {
        var doc = parse(file);
        require(
                !doc.containsKey("auto-sync") || doc.get("auto-sync") instanceof Boolean,
                "auto-sync must be true or false");
        autoSync = !Boolean.FALSE.equals(doc.get("auto-sync"));
        title = str(doc, "title");
        require(!title.isEmpty() && title.length() <= 20, "书名需 1~20 个字");
        locateRadius = number(doc, "locate-radius", 32, 0, 100);
        var conditions = new LinkedHashMap<String, Object>();
        scanBudget = number(doc, "scan-budget", 8, 0, 96);
        cooldown = number(doc, "cooldown", 300, 0, 86400);
        for (String kind : List.of("structures", "bosses")) {
            boolean boss = kind.equals("bosses");
            if (doc.get(kind) == null && boss) continue;
            for (var row : ((Map<?, ?>) doc.get(kind)).entrySet()) {
                String id = row.getKey().toString();
                var m = (Map<?, ?>) row.getValue();
                require(
                        id.matches("[a-z0-9_]{1,48}|[a-z][a-z0-9_]{0,31}:[a-z][a-z0-9_]{0,63}"),
                        "条目 ID 不符合要求 " + id);
                var price = new LinkedHashMap<Material, Integer>();
                if (m.get("price") instanceof Map<?, ?> cost)
                    for (Object raw : cost.keySet()) {
                        Material mat = Material.valueOf(raw.toString());
                        require(mat != Material.AIR && !mat.isLegacy(), "无效材料 " + mat);
                        price.put(mat, number(cost, raw.toString(), 0, 1, 2304));
                    }
                require(price.size() <= 8, "每个条目最多 8 种材料");
                var e =
                        new Entry(
                                id,
                                str(m, "name"),
                                Material.valueOf(str(m, "icon")),
                                str(m, "parent"),
                                str(m, "where"),
                                str(m, "rules"),
                                str(m, "story"),
                                str(m, "loot"),
                                str(m, "secret"),
                                ids(m, "keys"),
                                ids(m, "chests"),
                                Collections.unmodifiableMap(price),
                                str(m, "detect"),
                                number(m, "members", 1, 1, 24));
                require(
                        !e.name().isBlank() && e.name().length() <= 24 && e.boss() == boss,
                        "检查名称和父条目 " + id);
                if (boss) {
                    var parent = entries.get(e.parent());
                    require(
                            parent != null && !parent.boss() && !e.detect().isBlank(),
                            "缺少建筑或识别规则 " + id);
                    require(
                            !m.containsKey("section") && !m.containsKey("dimensions"),
                            "首领随所属建筑归类，请移除首领的 section 和 dimensions 字段 " + id);
                    directory.put(id, location(parent));
                    insert(byDetector, e.detect(), e);
                } else {
                    directory.put(id, Section.placement(e, m));
                    for (String key : e.keys()) {
                        insert(byKey, key, e);
                        if (m.containsKey("locate-spacing"))
                            spacingByKey.put(key, number(m, "locate-spacing", 96, 8, 512));
                    }
                    for (String key : e.chests()) insert(byChest, key, e);
                }
                insert(entries, id, e);
                if (m.containsKey("unlock")) conditions.put(id, m.get("unlock"));
            }
        }
        for (var binding : JournalImport.map(doc.get("bindings")).entrySet()) {
            var key = binding.getKey();
            var dest = (String) binding.getValue();
            require(
                    !entries.containsKey(key) && entries.containsKey(dest),
                    "Invalid entry binding " + key);
            bindings.put(key, dest);
        }
        progress = new Progress(entries, conditions);
    }

    static Map<String, Map<String, String>> legacyRows(Map<String, String> files) {
        Map<String, Map<String, String>> rows = new TreeMap<>();
        for (String value : files.values()) {
            Object list = parse(value).get("structures");
            if (!(list instanceof List<?> entries)) continue;
            for (Object obj : entries) {
                if (!(obj instanceof Map<?, ?> item)) continue;
                String key = str(item, "structure");
                if (!key.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") || key.startsWith("minecraft:"))
                    continue;
                rows.put(key, Map.of("key", key, "name", key, "section", "special"));
            }
        }
        return rows;
    }

    static String autoId(String origin) {
        return "auto_"
                + UUID.nameUUIDFromBytes(origin.getBytes(java.nio.charset.StandardCharsets.UTF_8))
                        .toString()
                        .replace("-", "");
    }

    static String safe(String value, int length) {
        value = value.strip();
        return value.codePointCount(0, value.length()) <= length
                ? value
                : value.substring(0, value.offsetByCodePoints(0, length));
    }

    void merge(Map<String, Map<String, String>> rows) {
        if (!autoSync) return;
        for (String origin : new TreeSet<>(rows.keySet())) {
            var row = rows.get(origin);
            String key = row.getOrDefault("key", ""), chest = row.getOrDefault("chest", "");
            String id = autoId(origin);
            if (entries.containsKey(id) || byKey.containsKey(key) || byChest.containsKey(chest))
                continue;
            String name = safe(row.getOrDefault("name", origin), 24);
            if (name.isBlank()) name = safe(origin, 24);
            Section section = Section.parse(row.getOrDefault("section", "special"));
            Entry e =
                    new Entry(
                            id,
                            name,
                            Material.MAP,
                            "",
                            safe(row.getOrDefault("where", section.title), 320),
                            safe(row.getOrDefault("rules", key.isEmpty() ? "" : key), 1600),
                            safe(row.getOrDefault("story", ""), 1600),
                            safe(row.getOrDefault("loot", ""), 1600),
                            safe(row.getOrDefault("secret", ""), 1600),
                            key.isEmpty() ? List.of() : List.of(key),
                            chest.isEmpty() ? List.of() : List.of(chest),
                            Map.of(),
                            "",
                            1);
            directory.put(id, Section.placement(e, Map.of("section", section.token())));
            entries.put(id, e);
            if (!key.isEmpty()) byKey.put(key, e);
            if (!chest.isEmpty()) byChest.put(chest, e);
            synced++;
        }
    }

    void validateItems() {
        for (var e : entries.values()) {
            require(e.icon().isItem() && !e.icon().isAir(), "图标必须是物品 " + e.id());
            for (var m : e.price().keySet()) require(m.isItem(), "材料必须是物品 " + m);
        }
    }

    List<Entry> list(boolean boss) {
        return entries.values().stream().filter(e -> e.boss() == boss).toList();
    }

    List<Entry> children(String parent) {
        return entries.values().stream().filter(e -> e.parent().equals(parent)).toList();
    }
}
