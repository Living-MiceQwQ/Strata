package com.strata.navigation;

import com.strata.survival.GearDurability;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/**
 * Durability-aware tool selection:
 * <ul>
 *   <li>Prefer {@code stone_pickaxe} over higher-tier pickaxes on ordinary soft stone blocks.</li>
 *   <li>When no effective tool exists in the inventory, pick an empty or non-damageable slot so
 *       mining dirt/gravel without a shovel (or stone without a pickaxe) never wastes tool durability.</li>
 * </ul>
 */
public final class ToolSelection {
    private static final Set<Block> SOFT_STONES = Set.of(
            Blocks.STONE,
            Blocks.COBBLESTONE,
            Blocks.MOSSY_COBBLESTONE,
            Blocks.GRANITE,
            Blocks.DIORITE,
            Blocks.ANDESITE,
            Blocks.TUFF,
            Blocks.CALCITE,
            Blocks.SANDSTONE,
            Blocks.RED_SANDSTONE,
            Blocks.NETHERRACK,
            Blocks.BASALT,
            Blocks.SMOOTH_BASALT,
            Blocks.BLACKSTONE,
            Blocks.TERRACOTTA,
            Blocks.DRIPSTONE_BLOCK
    );

    private ToolSelection() {}

    public static boolean isEffective(ItemStack stack, BlockState state) {
        if (stack == null || stack.isEmpty() || state == null) return false;
        if (stack.getDestroySpeed(state) > 1.0f) return true;
        return state.requiresCorrectToolForDrops() && stack.isCorrectToolForDrops(state);
    }

    public static boolean isSoftStone(BlockState state) {
        if (state == null) return false;
        return SOFT_STONES.contains(state.getBlock())
                && state.is(BlockTags.MINEABLE_WITH_PICKAXE)
                && !state.is(BlockTags.NEEDS_IRON_TOOL)
                && !state.is(BlockTags.NEEDS_DIAMOND_TOOL);
    }

    public static boolean isUsable(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        return !stack.isDamageableItem() || GearDurability.usable(stack) > 0;
    }

    /**
     * Picks the best slot that cannot lose durability: empty hotbar slot -> first non-damageable
     * hotbar slot -> empty backpack slot -> first non-damageable backpack slot -> {@code -1} (bare hand).
     */
    public static int safeNonDamageableSlot(List<ItemStack> inventory) {
        if (inventory == null || inventory.isEmpty()) return -1;
        int hotbarEnd = Math.min(9, inventory.size());
        for (int i = 0; i < hotbarEnd; i++) {
            ItemStack s = inventory.get(i);
            if (s == null || s.isEmpty()) return i;
        }
        for (int i = 0; i < hotbarEnd; i++) {
            ItemStack s = inventory.get(i);
            if (s != null && !s.isDamageableItem()) return i;
        }
        for (int i = hotbarEnd; i < inventory.size(); i++) {
            ItemStack s = inventory.get(i);
            if (s == null || s.isEmpty()) return i;
        }
        for (int i = hotbarEnd; i < inventory.size(); i++) {
            ItemStack s = inventory.get(i);
            if (s != null && !s.isDamageableItem()) return i;
        }
        return -1;
    }

    public static int chooseSlot(List<ItemStack> inventory, BlockState state, int defaultSlot) {
        return chooseSlot(inventory, state, defaultSlot, ToolSelection::isEffective, ToolSelection::isSoftStone);
    }

    static int chooseSlot(List<ItemStack> inventory, BlockState state, int defaultSlot,
                          BiPredicate<ItemStack, BlockState> effective,
                          Predicate<BlockState> softStone) {
        if (inventory == null || state == null) return defaultSlot;
        boolean replaceDefault = defaultSlot >= 0 && defaultSlot < inventory.size()
                && inventory.get(defaultSlot) != null && GearDurability.reserved(inventory.get(defaultSlot));
        int fallback = -1;
        int stonePickSlot = -1;
        for (int i = 0; i < inventory.size(); i++) {
            ItemStack s = inventory.get(i);
            if (s == null || s.isEmpty() || !isUsable(s)) continue;
            if (effective.test(s, state)) {
                if (fallback < 0 || replaceDefault && !inventory.get(fallback).isCorrectToolForDrops(state)
                        && s.isCorrectToolForDrops(state)) fallback = i;
                if (stonePickSlot < 0 && s.is(Items.STONE_PICKAXE)) {
                    stonePickSlot = i;
                }
            }
        }
        if (fallback < 0) {
            return safeNonDamageableSlot(inventory);
        }
        if (softStone.test(state) && stonePickSlot >= 0) {
            return stonePickSlot;
        }
        return replaceDefault ? fallback : defaultSlot;
    }
}
