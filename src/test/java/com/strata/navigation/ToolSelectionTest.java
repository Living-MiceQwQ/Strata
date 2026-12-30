package com.strata.navigation;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

class ToolSelectionTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    // Plain JUnit does not bind Minecraft datapack tags (MINEABLE_WITH_*), so pass
    // deterministic tag predicates mirroring vanilla tool/block effectiveness.
    private static final BiPredicate<ItemStack, net.minecraft.world.level.block.state.BlockState> VANILLA_EFFECTIVE = (stack, state) -> {
        var block = state.getBlock();
        boolean pickBlock = Set.of(Blocks.STONE, Blocks.GRANITE, Blocks.NETHERRACK, Blocks.DEEPSLATE, Blocks.IRON_ORE, Blocks.OBSIDIAN).contains(block);
        boolean shovelBlock = Set.of(Blocks.DIRT, Blocks.GRAVEL).contains(block);
        if (pickBlock) {
            return stack.is(Items.STONE_PICKAXE) || stack.is(Items.IRON_PICKAXE) || stack.is(Items.DIAMOND_PICKAXE);
        }
        if (shovelBlock) {
            return stack.is(Items.STONE_SHOVEL) || stack.is(Items.IRON_SHOVEL);
        }
        return false;
    };

    private static final Predicate<net.minecraft.world.level.block.state.BlockState> SOFT_STONE =
            state -> Set.of(Blocks.STONE, Blocks.GRANITE, Blocks.NETHERRACK).contains(state.getBlock());

    @Test
    void prefersStonePickaxeOnSoftStoneButNotDeepslateOrOre() {
        var inv = List.of(
                new ItemStack(Items.DIAMOND_PICKAXE),
                new ItemStack(Items.IRON_PICKAXE),
                new ItemStack(Items.STONE_PICKAXE),
                new ItemStack(Items.COBBLESTONE, 16)
        );
        assertEquals(2, ToolSelection.chooseSlot(inv, Blocks.STONE.defaultBlockState(), 0, VANILLA_EFFECTIVE, SOFT_STONE));
        assertEquals(2, ToolSelection.chooseSlot(inv, Blocks.GRANITE.defaultBlockState(), 0, VANILLA_EFFECTIVE, SOFT_STONE));
        assertEquals(2, ToolSelection.chooseSlot(inv, Blocks.NETHERRACK.defaultBlockState(), 0, VANILLA_EFFECTIVE, SOFT_STONE));
        assertEquals(0, ToolSelection.chooseSlot(inv, Blocks.DEEPSLATE.defaultBlockState(), 0, VANILLA_EFFECTIVE, SOFT_STONE));
        assertEquals(0, ToolSelection.chooseSlot(inv, Blocks.IRON_ORE.defaultBlockState(), 0, VANILLA_EFFECTIVE, SOFT_STONE));
        assertEquals(0, ToolSelection.chooseSlot(inv, Blocks.OBSIDIAN.defaultBlockState(), 0, VANILLA_EFFECTIVE, SOFT_STONE));
    }

    @Test
    void neverUsesDamageableToolWhenNoEffectiveToolExists() {
        // Dirt with only a pickaxe and cobblestone -> must pick cobblestone (slot 1), NOT pickaxe (slot 0)
        var dirtNoShovel = List.of(
                new ItemStack(Items.IRON_PICKAXE),
                new ItemStack(Items.COBBLESTONE, 32)
        );
        assertEquals(1, ToolSelection.chooseSlot(dirtNoShovel, Blocks.DIRT.defaultBlockState(), 0, VANILLA_EFFECTIVE, SOFT_STONE));
        assertEquals(1, ToolSelection.chooseSlot(dirtNoShovel, Blocks.GRAVEL.defaultBlockState(), 0, VANILLA_EFFECTIVE, SOFT_STONE));

        // Stone with only a shovel and bread -> must pick bread (slot 1), NOT shovel (slot 0)
        var stoneNoPick = List.of(
                new ItemStack(Items.IRON_SHOVEL),
                new ItemStack(Items.BREAD, 4)
        );
        assertEquals(1, ToolSelection.chooseSlot(stoneNoPick, Blocks.STONE.defaultBlockState(), 0, VANILLA_EFFECTIVE, SOFT_STONE));

        // Only damageable tools in entire inventory -> bare hand (-1)
        var toolsOnly = List.of(new ItemStack(Items.IRON_PICKAXE));
        assertEquals(-1, ToolSelection.chooseSlot(toolsOnly, Blocks.DIRT.defaultBlockState(), 0, VANILLA_EFFECTIVE, SOFT_STONE));

        // Dirt WITH a shovel -> keep effective shovel (slot 1)
        var dirtWithShovel = List.of(
                new ItemStack(Items.IRON_PICKAXE),
                new ItemStack(Items.STONE_SHOVEL),
                new ItemStack(Items.COBBLESTONE, 8)
        );
        assertEquals(1, ToolSelection.chooseSlot(dirtWithShovel, Blocks.DIRT.defaultBlockState(), 1, VANILLA_EFFECTIVE, SOFT_STONE));
    }
}
