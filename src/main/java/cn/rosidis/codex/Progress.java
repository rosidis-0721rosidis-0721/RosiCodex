package cn.rosidis.codex;

import static cn.rosidis.codex.Catalog.require;

import java.util.*;

/** Immutable rule graph. State is held only by Archive, never by a rule or by a player object. */
final class Progress {
    interface Test {
        boolean passes(Archive a, UUID user);

        String hint(Archive a, UUID user);
    }

    private final Map<String, Test> rules = new LinkedHashMap<>();
    private final Map<String, Set<String>> dependents = new HashMap<>(), refs = new HashMap<>();
    private final Map<String, Catalog.Entry> pages;
    private int nodes;

    Progress(Map<String, Catalog.Entry> pages, Map<String, Object> definitions) {
        this.pages = pages;
        definitions.forEach((key, value) -> rules.put(key, compile(key, value, 0)));
        Set<String> done = new HashSet<>();
        for (String key : rules.keySet()) visit(key, new HashSet<>(), done);
    }

    private void visit(String id, Set<String> path, Set<String> done) {
        if (done.contains(id)) return;
        require(path.size() < 64 && path.add(id), "解锁引用成环或过深 " + id);
        for (String child : refs.getOrDefault(id, Set.of())) visit(child, path, done);
        path.remove(id);
        done.add(id);
    }

    private Test compile(String owner, Object node, int depth) {
        require(++nodes <= 8192 && depth <= 10 && node instanceof Map<?, ?>, "无效条件 " + owner);
        var m = (Map<?, ?>) node;
        String op =
                m.keySet().stream()
                        .map(Object::toString)
                        .filter(k -> !k.equals("count"))
                        .findFirst()
                        .orElse("");
        if (op.equals("all") || op.equals("any")) {
            require(
                    m.size() == 1
                            && m.get(op) instanceof List<?> l
                            && !l.isEmpty()
                            && l.size() <= 32,
                    "组合条件不能为空 " + owner);
            var tests =
                    ((List<?>) m.get(op)).stream().map(v -> compile(owner, v, depth + 1)).toList();
            return new Test() {
                public boolean passes(Archive a, UUID u) {
                    return op.equals("all")
                            ? tests.stream().allMatch(t -> t.passes(a, u))
                            : tests.stream().anyMatch(t -> t.passes(a, u));
                }

                public String hint(Archive a, UUID u) {
                    var s = new StringJoiner("、", op.equals("all") ? "全部（" : "任选（", "）");
                    for (var t : tests) s.add(t.hint(a, u));
                    return s.toString();
                }
            };
        }
        String id = Catalog.str(m, op);
        var e = pages.get(id);
        require(
                e != null && Set.of("visits", "kills", "discovered", "unlocked").contains(op),
                "未知条件或条目 " + owner + " / " + op + " " + id);
        require(
                m.size() == 1
                        || m.size() == 2
                                && m.get("count") instanceof Integer
                                && (op.equals("visits") || op.equals("kills")),
                "条件字段不符 " + owner);
        require(
                !(op.equals("visits") && e.boss() || op.equals("kills") && !e.boss()),
                "到访需建筑，击败需首领 " + id);
        int target = Catalog.number(m, "count", 1, 1, 1000000);
        dependents.computeIfAbsent(id, k -> new LinkedHashSet<>()).add(owner);
        if (op.equals("unlocked")) refs.computeIfAbsent(owner, k -> new LinkedHashSet<>()).add(id);
        return new Test() {
            int total(Archive a, UUID u) {
                return switch (op) {
                    case "visits" -> a.visits(u, id);
                    case "kills" -> a.kills(u, id);
                    case "unlocked" -> open(a, u, id) ? 1 : 0;
                    default -> discovered(a, u, id) ? 1 : 0;
                };
            }

            public boolean passes(Archive a, UUID u) {
                return total(a, u) >= target;
            }

            public String hint(Archive a, UUID u) {
                return switch (op) {
                            case "visits" -> "到访不同地点 ";
                            case "kills" -> "击败 ";
                            case "unlocked" -> "解封 ";
                            default -> "发现 ";
                        }
                        + e.name()
                        + " "
                        + total(a, u)
                        + "/"
                        + target;
            }
        };
    }

    boolean discovered(Archive a, UUID user, String id) {
        return pages.get(id).boss() ? a.kills(user, id) > 0 : a.first(user, id) > 0;
    }

    boolean open(Archive a, UUID user, String id) {
        return a.unlocked(user, id) || !rules.containsKey(id) && discovered(a, user, id);
    }

    String hint(Archive a, UUID user, String id) {
        if (rules.containsKey(id)) return rules.get(id).hint(a, user);
        return pages.get(id).boss() ? "亲手完成最后一击，解锁这段往事。组合首领须击败最后存活的一员。" : "到访此地后再翻开这一页。";
    }

    // null performs a one-time catch-up at login/reload. Normal changes traverse only related
    // edges.
    List<String> evaluate(Archive a, UUID u, String change) {
        var queue = new ArrayDeque<String>();
        if (change == null) queue.addAll(pages.keySet());
        else {
            queue.add(change);
            queue.addAll(dependents.getOrDefault(change, Set.of()));
        }
        List<String> result = new ArrayList<>();
        while (!queue.isEmpty()) {
            String id = queue.remove();
            if (a.unlocked(u, id)) continue;
            boolean ready =
                    rules.containsKey(id) ? rules.get(id).passes(a, u) : discovered(a, u, id);
            if (ready && a.unlock(u, id)) {
                result.add(id);
                queue.addAll(dependents.getOrDefault(id, Set.of()));
            }
        }
        return List.copyOf(result);
    }
}
