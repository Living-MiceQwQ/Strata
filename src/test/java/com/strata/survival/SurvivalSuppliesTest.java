package com.strata.survival;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SurvivalSuppliesTest {
    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void addsMainInventoryAndOffhandShieldDurability() {
        var carried = List.of(shieldWithDurability(20));

        assertEquals("20/30", SurvivalSupplies.shortages(carried, List.of()).get("shield_durability"));
        assertEquals("29/30", SurvivalSupplies.shortages(carried, List.of(shieldWithDurability(9)))
                .get("shield_durability"));
        assertFalse(SurvivalSupplies.shortages(carried, List.of(shieldWithDurability(10)))
                .containsKey("shield_durability"));
    }

    @Test
    void computesFoodReserveFromOrdinaryCarriedFoodOnly() {
        var meat = new ItemStack(Items.COOKED_BEEF, 9);
        assertEquals(152.64, SurvivalFood.reservePoints(meat), 0.00001);
        assertFalse(SurvivalSupplies.shortages(List.of(meat), List.of()).containsKey("food_reserve"));

        var carried = List.of(new ItemStack(Items.COOKED_BEEF, 8), new ItemStack(Items.ROTTEN_FLESH, 64),
                new ItemStack(Items.SPIDER_EYE, 64), new ItemStack(Items.PUFFERFISH, 64),
                new ItemStack(Items.GOLDEN_APPLE, 64));
        assertEquals("135.68/150 FRP", SurvivalSupplies.shortages(carried, List.of(meat)).get("food_reserve"));
    }

    @Test
    void warnsWhenExactlyFiveMainInventorySlotsAreFree() {
        var carried = new ArrayList<>(Collections.nCopies(36, ItemStack.EMPTY));
        Collections.fill(carried.subList(0, 30), new ItemStack(Items.COBBLESTONE));

        assertFalse(SurvivalSupplies.shortages(carried, List.of()).containsKey("free_slots"));
        carried.set(30, new ItemStack(Items.COBBLESTONE));
        assertTrue(SurvivalSupplies.shortages(carried, List.of()).containsKey("free_slots"));
    }

    @Test
    void requiresAFilledWaterBucketInCarriedSlots() {
        var emptyBucket = new ItemStack(Items.BUCKET);
        var waterBucket = new ItemStack(Items.WATER_BUCKET);
        assertEquals("missing", SurvivalSupplies.shortages(List.of(emptyBucket), List.of(waterBucket)).get("water_bucket"));
        assertFalse(SurvivalSupplies.shortages(List.of(waterBucket), List.of()).containsKey("water_bucket"));
    }

    private static ItemStack shieldWithDurability(int remaining) {
        ItemStack shield = new ItemStack(Items.SHIELD);
        shield.setDamageValue(shield.getMaxDamage() - remaining);
        return shield;
    }
}
