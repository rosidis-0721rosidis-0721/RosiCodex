package cn.rosidis.codex;

import static org.bukkit.World.Environment.*;

import org.bukkit.Material;
import org.bukkit.World;

import java.util.*;

enum Section {
    OVERWORLD("主世界", Material.GRASS_BLOCK, 19),
    END("末地", Material.END_STONE, 21),
    NETHER("地狱", Material.NETHERRACK, 23),
    SPECIAL("特殊", Material.NETHER_STAR, 25);
    final String title;
    final Material icon;
    final int slot;

    Section(String name, Material mat, int slot) {
        this.title = name;
        this.icon = mat;
        this.slot = slot;
    }

    String token() {
        return name().toLowerCase(Locale.ROOT);
    }

    static Section parse(String s) {
        for (var v : values()) if (s.equalsIgnoreCase(v.token()) || s.equals(v.title)) return v;
        throw new IllegalArgumentException("未知板块 " + s);
    }

    record Placement(Section section, Set<World.Environment> dimensions) {
        boolean accepts(World.Environment world) {
            return dimensions.isEmpty() || dimensions.contains(world);
        }

        String label() {
            if (dimensions.isEmpty()) return "按本世界记录";
            var values = new ArrayList<String>();
            if (dimensions.contains(NORMAL)) values.add("主世界");
            if (dimensions.contains(THE_END)) values.add("末地");
            if (dimensions.contains(World.Environment.NETHER)) values.add("地狱");
            if (dimensions.contains(CUSTOM)) values.add("自定义世界");
            return String.join("、", values);
        }
    }

    static Placement placement(Catalog.Entry e, Map<?, ?> row) {
        String raw = Catalog.str(row, "section");
        Section sec = raw.isEmpty() ? SPECIAL : parse(raw);
        Set<World.Environment> worlds = EnumSet.noneOf(World.Environment.class);
        if (row.containsKey("dimensions")) {
            if (!(row.get("dimensions") instanceof List<?> list) || list.isEmpty())
                throw new IllegalArgumentException(e.id() + " 的 dimensions 需要非空列表");
            for (Object x : list)
                worlds.add(
                        switch (x.toString().toLowerCase(Locale.ROOT)) {
                            case "overworld", "normal" -> NORMAL;
                            case "end", "the_end" -> THE_END;
                            case "nether" -> World.Environment.NETHER;
                            case "custom" -> CUSTOM;
                            default -> throw new IllegalArgumentException(e.id() + " 不支持的维度 " + x);
                        });
        } else
            switch (sec) {
                case OVERWORLD -> worlds.add(NORMAL);
                case END -> worlds.add(THE_END);
                case NETHER -> worlds.add(World.Environment.NETHER);
                case SPECIAL -> {}
            }
        if (sec != SPECIAL && worlds.size() > 1)
            throw new IllegalArgumentException(e.id() + " 跨维度建筑请归入 special");
        if (sec != SPECIAL
                && !worlds.contains(
                        switch (sec) {
                            case END -> THE_END;
                            case NETHER -> World.Environment.NETHER;
                            default -> NORMAL;
                        })) throw new IllegalArgumentException(e.id() + " 的板块与维度不一致");
        return new Placement(sec, Set.copyOf(worlds));
    }
}
