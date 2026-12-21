package cn.rosidis.codex;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.*;

final class Price {
    static String label(Material m) {
        return m.name();
    }

    static int[] plan(Map<Material, Integer> bill, Material[] types, int[] amounts) {
        if (bill.isEmpty() || types.length != amounts.length) return null;
        Map<Material, Integer> left = new HashMap<>(bill);
        int[] take = new int[amounts.length];
        for (int i = 0; i < types.length; i++) {
            if (types[i] == null || amounts[i] <= 0) continue;
            int n = left.getOrDefault(types[i], 0);
            if (n <= 0) continue;
            take[i] = Math.min(n, amounts[i]);
            left.put(types[i], n - take[i]);
        }
        return left.values().stream().anyMatch(n -> n != 0) ? null : take;
    }

    static boolean pay(PlayerInventory inventory, Map<Material, Integer> bill) {
        return check(inventory, bill, true);
    }

    static boolean available(PlayerInventory inventory, Map<Material, Integer> bill) {
        return check(inventory, bill, false);
    }

    private static boolean check(
            PlayerInventory inventory, Map<Material, Integer> bill, boolean commit) {
        var stacks = inventory.getStorageContents();
        Material[] types = new Material[stacks.length];
        int[] amounts = new int[types.length];
        for (int i = 0; i < stacks.length; i++) {
            ItemStack s = stacks[i];
            if (s == null || !bill.containsKey(s.getType())) continue;
            if (s.isSimilar(new ItemStack(s.getType()))) {
                types[i] = s.getType();
                amounts[i] = s.getAmount();
            }
        }
        int[] take = plan(bill, types, amounts);
        if (take == null) return false;
        if (!commit) return true;
        for (int i = 0; i < take.length; i++)
            if (take[i] != 0) {
                int n = amounts[i] - take[i];
                if (n == 0) stacks[i] = null;
                else {
                    stacks[i] = stacks[i].clone();
                    stacks[i].setAmount(n);
                }
            }
        inventory.setStorageContents(stacks);
        return true;
    }

    private Price() {}
}
