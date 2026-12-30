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

        assertEquals("20", SurvivalSupplies.shortages(carried, List.of()).get("shield_durability"));
        assertEquals("29", SurvivalSupplies.shortages(carried, List.of(shieldWithDurability(9)))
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
        assertEquals("low", SurvivalSupplies.shortages(carried, List.of(meat)).get("food_reserve"));
        assertEquals("missing", SurvivalSupplies.shortages(List.of(), List.of()).get("food_reserve"));
    }

    @Test
    void distinguishesMissingGearFromWornToolsAndOnlyNamesSeverelyWornExtras() {
        ItemStack wings = new ItemStack(Items.ELYTRA);
        wings.setDamageValue(432 - 43);
        ItemStack bow = new ItemStack(Items.BOW);
        bow.setDamageValue(384 - 39);
        var shortages = SurvivalSupplies.shortages(backpack(shieldWithDurability(17), wings, bow,
                new ItemStack(Items.BREAD)), List.of());
        assertEquals("missing", shortages.get("helmet_durability"));
        assertEquals("Low durability: shield (17), elytra (43/432). Low food reserve. "
                        + "Missing water bucket, helmet, chestplate, legging, boots, axe, sword, pickaxe. "
                        + "Restock or repair when safe.",
                SurvivalSupplies.message(shortages));
        ItemStack shovel = new ItemStack(Items.DIAMOND_SHOVEL);
        shovel.setDamageValue(1561 - 120);
        assertEquals("Low durability: diamond shovel (120/1561). Missing food, helmet, chestplate, legging, "
                        + "boots, axe, sword, shield, pickaxe. Restock or repair when safe.",
                SurvivalSupplies.message(SurvivalSupplies.shortages(backpack(shovel, new ItemStack(Items.WATER_BUCKET)), List.of())));
    }

    private static List<ItemStack> backpack(ItemStack... items) {
        var slots = new ArrayList<>(List.of(items));
        slots.addAll(Collections.nCopies(36 - slots.size(), ItemStack.EMPTY));
        return slots;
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

    @Test
    void cooldownAndHysteresisPreventRepeatedSupplySpam() {
        var notified = new java.util.HashMap<String, Long>();
        var prev = java.util.Map.of("axe_durability", "missing", "free_slots", "5");
        // Same keys -> no emit
        assertFalse(SurvivalSupplies.shouldEmit(prev, prev, notified, 100L, 1200L));
        // Key recently notified clears then immediately re-triggers -> suppressed by cooldown
        notified.put("free_slots", 500L);
        assertFalse(SurvivalSupplies.shouldEmit(
                java.util.Map.of("axe_durability", "missing"), prev, notified, 800L, 1200L));
        assertTrue(SurvivalSupplies.shouldEmit(
                java.util.Map.of("axe_durability", "missing"), prev, notified, 1800L, 1200L));
        // Worsening low -> missing always emits immediately
        assertTrue(SurvivalSupplies.shouldEmit(
                java.util.Map.of("food_reserve", "low"),
                java.util.Map.of("food_reserve", "missing"), notified, 800L, 1200L));

        // Hysteresis keeps free_slots shortage active until >= 9 slots are free
        var sevenFree = new ArrayList<>(Collections.nCopies(36, ItemStack.EMPTY));
        Collections.fill(sevenFree.subList(0, 29), new ItemStack(Items.COBBLESTONE));
        assertFalse(SurvivalSupplies.shortages(sevenFree, List.of(), null).containsKey("free_slots"));
        assertTrue(SurvivalSupplies.shortages(sevenFree, List.of(), java.util.Map.of("free_slots", "5")).containsKey("free_slots"));
    }

    private static ItemStack shieldWithDurability(int remaining) {
        ItemStack shield = new ItemStack(Items.SHIELD);
        shield.setDamageValue(shield.getMaxDamage() - remaining);
        return shield;
    }
}
