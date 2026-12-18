package cn.rosidis.codex;

import static cn.rosidis.codex.Catalog.*;

import org.yaml.snakeyaml.Yaml;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Merge in memory only. Reject ambiguous automatic definitions. Manual fields have priority. */
final class JournalImport {
    static Map<String, Object> map(Object o) {
        Map<String, Object> copy = new LinkedHashMap<>();
        if (o != null) ((Map<?, ?>) o).forEach((k, v) -> copy.put((String) k, v));
        return copy;
    }

    // Keep legacy storage keys. A binding is a single hop and never rewrites a save file.
    private static Object rewrite(Object o, Map<String, String> binding) {
        if (o instanceof List<?> l) return l.stream().map(v -> rewrite(v, binding)).toList();
        if (!(o instanceof Map)) return o;
        var m = map(o);
        m.replaceAll(
                (k, v) ->
                        v instanceof String id
                                        && Set.of("visits", "kills", "unlocked", "discovered")
                                                .contains(k)
                                ? binding.getOrDefault(id, id)
                                : rewrite(v, binding));
        return m;
    }

    private static Set<String> identifiers(Map<String, Object> m) {
        var names = new HashSet<String>();
        for (String k : List.of("keys", "chests"))
            for (var value : ids(m, k)) names.add(k + "/" + value);
        if (m.containsKey("detect")) names.add("detect/" + str(m, "detect"));
        return names;
    }

    static String combine(String base, List<String> sources) {
        var root = map(parse(base));
        Map<String, String> bindings = new TreeMap<>();
        var raw = map(root.get("bindings"));
        for (var r : raw.entrySet()) {
            String key = r.getKey(), target = (String) r.getValue();
            require(
                    key.contains(":")
                            && target != null
                            && !raw.containsKey(target)
                            && !bindings.containsValue(target),
                    "循环或歧义绑定 " + key);
            bindings.put(key, target);
        }
        var docs = sources.stream().map(Catalog::parse).toList();
        for (String group : List.of("structures", "bosses")) {
            var manual = map(root.get(group));
            var auto = new LinkedHashMap<String, Object>();
            for (var doc : docs) {
                var m = map(doc.get(group));
                for (var r : m.entrySet()) {
                    String id = r.getKey();
                    require(
                            id.contains(":") && auto.putIfAbsent(id, r.getValue()) == null,
                            "重复或无命名空间的自动条目 " + id);
                }
            }
            var owners = new HashMap<String, String>();
            for (var x : manual.entrySet())
                for (String k : identifiers(map(x.getValue()))) owners.put(k, x.getKey());
            for (var r : auto.entrySet()) {
                String id = r.getKey();
                var page = map(r.getValue());
                var matches = new HashSet<String>();
                for (String k : identifiers(page))
                    if (owners.containsKey(k)) matches.add(owners.get(k));
                require(matches.size() <= 1, "条目对应多个旧 ID " + id + " " + matches);
                if (!matches.isEmpty() && !matches.contains(id)) {
                    String old = matches.iterator().next();
                    require(
                            !manual.containsKey(id)
                                    && !auto.containsKey(old)
                                    && !bindings.containsKey(old)
                                    && !bindings.containsValue(id)
                                    && (bindings.containsKey(id)
                                            ? bindings.get(id).equals(old)
                                            : !bindings.containsValue(old)),
                            "绑定冲突 " + id);
                    bindings.put(id, old);
                }
                String target = bindings.getOrDefault(id, id);
                require(
                        id.equals(target) || (!manual.containsKey(id) && !auto.containsKey(target)),
                        "绑定目标有歧义 " + id);
                page.putAll(map(manual.get(target)));
                manual.put(target, page);
            }
            root.put(group, manual);
        }
        for (String group : List.of("structures", "bosses")) {
            var rows = map(root.get(group));
            rows.replaceAll(
                    (k, v) -> {
                        var page = map(v);
                        if (page.get("parent") instanceof String id)
                            page.put("parent", bindings.getOrDefault(id, id));
                        if (page.containsKey("unlock"))
                            page.put("unlock", rewrite(page.get("unlock"), bindings));
                        return page;
                    });
            root.put(group, rows);
        }
        root.put("bindings", bindings);
        return new Yaml().dump(root);
    }

    static List<String> local(Path home) throws IOException {
        var folder = Files.createDirectories(home.resolve("packs"));
        var list = new ArrayList<String>();
        try (var stream = Files.list(folder)) {
            for (Path p : stream.filter(f -> f.toString().endsWith(".yml")).sorted().toList()) {
                require(
                        list.size() < 64
                                && Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)
                                && Files.size(p) <= 262144,
                        "图鉴包超限 " + p);
                list.add(Files.readString(p));
            }
        }
        return list;
    }
}
