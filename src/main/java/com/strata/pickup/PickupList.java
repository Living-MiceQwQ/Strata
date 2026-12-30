package com.strata.pickup;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Only the companion's edits are persisted. New items and tag reloads still receive their defaults. */
public final class PickupList {
    public record Rule(int count, int priority) {
        private static final Codec<Rule> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.intRange(-1, Integer.MAX_VALUE).fieldOf("count").forGetter(Rule::count),
                Codec.INT.fieldOf("priority").forGetter(Rule::priority)).apply(instance, Rule::new));

        public boolean wants(int carried) {
            return count == -1 || carried < count;
        }

        public boolean prefer(double distance, Rule current, double bestDistance) {
            return current == null || priority > current.priority || priority == current.priority && distance < bestDistance;
        }
    }

    public static final Codec<PickupList> CODEC = Codec.unboundedMap(Identifier.CODEC, Rule.CODEC)
            .xmap(PickupList::new, list -> list.edits);
    private static final Rule DISABLED = new Rule(0, 0);
    private static final Rule DEFAULT = new Rule(-1, 0);
    private static final Set<String> RESOURCES = Set.of(
            "coal", "charcoal", "diamond", "redstone", "emerald", "lapis_lazuli", "quartz", "amethyst_shard",
            "glowstone", "glowstone_dust", "ancient_debris", "netherite_scrap", "flint", "obsidian",
            "raw_gold", "raw_iron", "raw_copper", "raw_gold_block", "raw_iron_block", "raw_copper_block",
            "wheat", "potato", "carrot", "beetroot", "sugar_cane", "melon", "pumpkin", "cocoa_beans",
            "nether_wart", "bamboo", "cactus", "kelp", "red_mushroom", "brown_mushroom", "pitcher_pod",
            "torchflower", "pitcher_plant", "cake", "crimson_stem", "warped_stem", "stripped_crimson_stem",
            "stripped_warped_stem", "bow", "crossbow", "arrow", "spectral_arrow", "tipped_arrow", "string",
            "slime_ball", "gunpowder", "totem_of_undying", "breeze_rod", "ghast_tear", "shulker_shell",
            "nether_star", "blaze_rod", "ender_pearl");
    private final Map<Identifier, Rule> edits;

    public PickupList() {
        this(Map.of());
    }

    private PickupList(Map<Identifier, Rule> edits) {
        this.edits = new HashMap<>(edits);
    }

    public Rule rule(Item item) {
        var id = BuiltInRegistries.ITEM.getKey(item);
        var override = edits.get(id);
        if (override != null) return override;
        var tags = item.builtInRegistryHolder();
        if (item.components().has(DataComponents.FOOD) && com.strata.survival.SurvivalFood.worthCollecting(item.getDefaultInstance()) || tags.is(ItemTags.ARROWS) || tags.is(ItemTags.LOGS)
                || tags.is(ItemTags.WOOL) || tags.is(ItemTags.VILLAGER_PLANTABLE_SEEDS)
                || item instanceof BlockItem block && block.getBlock().defaultBlockState().is(BlockTags.CROPS)) {
            return DEFAULT;
        }
        String path = id.getPath();
        return RESOURCES.contains(path) || path.endsWith("_log") || path.endsWith("_ore")
                || path.endsWith("_ingot") || path.endsWith("_nugget") || path.endsWith("_seeds")
                || path.endsWith("_wool") ? DEFAULT : DISABLED;
    }

    public void set(Item item, int count, int priority) {
        if (count < -1) throw new IllegalArgumentException("The inventory goal must be -1 or greater");
        edits.put(BuiltInRegistries.ITEM.getKey(item), new Rule(count, priority));
    }

    public void remove(Item item) {
        edits.put(BuiltInRegistries.ITEM.getKey(item), DISABLED);
    }

    public boolean wants(ItemStack drop, Iterable<ItemStack> inventory) {
        Rule rule = rule(drop.getItem());
        if (rule.count() < 1) return rule.count() == -1;
        int amount = 0;
        for (var stack : inventory) {
            if (stack.is(drop.getItem())) amount += stack.getCount();
        }
        return rule.wants(amount);
    }

    public void reset() {
        edits.clear();
    }

    public void restore(PickupList saved) {
        if (saved != this) {
            edits.clear();
            edits.putAll(saved.edits);
        }
    }
}
