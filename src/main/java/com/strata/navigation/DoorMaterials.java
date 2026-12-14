package com.strata.navigation;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A door needs one species. Only the four workbench cells can mix species. */
record DoorMaterials(Item door, Map<Item, Integer> convert, List<Item> table) {
    static DoorMaterials plan(List<ItemStack> inventory, boolean stationAvailable) {
        Map<Item, Integer> boards = new LinkedHashMap<>();
        Map<Item, Integer> logs = new LinkedHashMap<>();
        for (ItemStack stack : inventory) {
            if (stack.isEmpty()) continue;
            if (stack.is(Items.CRAFTING_TABLE)) stationAvailable = true;
            Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (!id.getNamespace().equals("minecraft")) continue;
            String name = id.getPath();
            if (name.endsWith("_planks")) {
                boards.merge(stack.getItem(), stack.getCount(), Integer::sum);
                continue;
            }
            String log = name.replaceFirst("^stripped_", "");
            String wood = log.equals("bamboo_block") ? "bamboo" : log.replaceFirst("_(log|wood|stem|hyphae)$", "");
            if (wood.equals(log)) continue;
            Item plank = BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(wood + "_planks"));
            if (plank == Items.AIR) continue;
            boards.putIfAbsent(plank, 0);
            logs.merge(plank, stack.getCount(), Integer::sum);
        }

        DoorMaterials best = null;
        for (Item wood : boards.keySet()) {
            String doorId = BuiltInRegistries.ITEM.getKey(wood).getPath().replace("_planks", "_door");
            Item door = BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(doorId));
            if (door == Items.AIR) continue;
            var available = new LinkedHashMap<>(boards);
            var raw = new LinkedHashMap<>(logs);
            Map<Item, Integer> convert = new LinkedHashMap<>();
            if (!take(wood, 6, available, raw, convert)) continue;
            List<Item> table = new ArrayList<>();
            if (!stationAvailable) {
                for (int i = 0; i < 4; i++) {
                    Item next = available.entrySet().stream().filter(e -> e.getValue() > 0)
                            .map(Map.Entry::getKey).findFirst().orElseGet(() -> raw.entrySet().stream()
                                    .filter(e -> e.getValue() > 0).map(Map.Entry::getKey).findFirst().orElse(null));
                    if (next == null || !take(next, 1, available, raw, convert)) return null;
                    table.add(next);
                }
            }
            if (best == null || convert.size() < best.convert.size()) {
                best = new DoorMaterials(door, Map.copyOf(convert), List.copyOf(table));
            }
        }
        return best;
    }

    private static boolean take(Item wood, int amount, Map<Item, Integer> boards, Map<Item, Integer> logs,
                                Map<Item, Integer> convert) {
        int yield = wood == Items.BAMBOO_PLANKS ? 2 : 4;
        while (boards.get(wood) < amount && logs.getOrDefault(wood, 0) > 0) {
            logs.merge(wood, -1, Integer::sum);
            boards.merge(wood, yield, Integer::sum);
            convert.merge(wood, yield, Integer::sum);
        }
        return boards.merge(wood, -amount, Integer::sum) >= 0;
    }
}
