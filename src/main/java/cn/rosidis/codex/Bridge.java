package cn.rosidis.codex;

import org.bukkit.entity.LivingEntity;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.*;
import java.util.logging.Level;

final class Bridge {
    private Plugin other;
    private Method boss;
    private final RosiCodex plugin;
    private boolean warned;

    Bridge(RosiCodex plugin) {
        this.plugin = plugin;
    }

    @SuppressWarnings("unchecked")
    void connect(Catalog catalog) {
        var target = plugin.getServer().getPluginManager().getPlugin("RosiStructGPT");
        if (target == null || !target.isEnabled()) {
            plugin.getLogger().info("独立模式 · 未启用 RosiStructGPT");
            return;
        }
        try {
            var type = target.getClass();
            boss = type.getMethod("codexBoss", LivingEntity.class);
            if (catalog.autoSync) {
                try {
                    var rows =
                            (Map<String, Map<String, String>>)
                                    type.getMethod("codexEntries").invoke(target);
                    catalog.merge(rows);
                } catch (NoSuchMethodException previous) {
                    var files =
                            (Map<String, String>) type.getMethod("codexPlacements").invoke(target);
                    catalog.merge(Catalog.legacyRows(files));
                }
            }
            other = target;
            catalog.linked = true;
            plugin.getLogger()
                    .info("已连接 / Connected to RosiStructGPT · " + catalog.synced + " synced");
        } catch (NoSuchMethodException ex) {
            catalog.linked = false;
            plugin.getLogger().warning("未找到新版联动接口。使用独立模式。");
        } catch (Exception | LinkageError ex) {
            catalog.linked = false;
            plugin.getLogger().log(Level.WARNING, "联动信息读取失败，仍可浏览图鉴", ex);
        }
    }

    @SuppressWarnings("unchecked")
    Map<String, String> boss(LivingEntity entity) {
        if (other != null && other.isEnabled())
            try {
                return (Map<String, String>) boss.invoke(other, entity);
            } catch (Exception | LinkageError ex) {
                if (!warned) {
                    warned = true;
                    plugin.getLogger().log(Level.WARNING, "读取首领身份失败", ex);
                }
            }
        return Map.of();
    }
}
