package com.strata.navigation;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DoorCraftTest {
    @BeforeAll
    static void bootstrapMinecraft() {
        NavigationWorld.bootstrap();
    }

    @Test
    void aTableSavesFourPlanksAndOneLogCannotMakeADoor() {
        var logs = List.of(new ItemStack(Items.STRIPPED_CRIMSON_STEM, 2));
        assertNull(DoorMaterials.plan(logs, false));
        assertEquals(Items.CRIMSON_DOOR, DoorMaterials.plan(logs, true).door());
        assertNull(DoorMaterials.plan(List.of(new ItemStack(Items.BAMBOO_BLOCK, 2)), true));
        assertEquals(Items.BAMBOO_DOOR, DoorMaterials.plan(List.of(new ItemStack(Items.BAMBOO_BLOCK, 3),
                new ItemStack(Items.CRAFTING_TABLE)), false).door());
    }

    @Test
    void neverSpendTheOnlySixMatchingPlanksOnAWorkbench() {
        var kit = DoorMaterials.plan(List.of(new ItemStack(Items.OAK_PLANKS, 6),
                new ItemStack(Items.SPRUCE_LOG)), false);
        assertNotNull(kit);
        assertEquals(Items.OAK_DOOR, kit.door());
        assertEquals(List.of(Items.SPRUCE_PLANKS, Items.SPRUCE_PLANKS, Items.SPRUCE_PLANKS,
                Items.SPRUCE_PLANKS), kit.table());
        assertEquals(4, kit.convert().get(Items.SPRUCE_PLANKS));
        assertNull(DoorMaterials.plan(List.of(new ItemStack(Items.OAK_PLANKS, 5),
                new ItemStack(Items.SPRUCE_PLANKS, 5)), false));
    }
}
