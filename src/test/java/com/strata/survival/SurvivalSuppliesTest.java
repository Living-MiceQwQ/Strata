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
                new ItemStack(Items.BREAD), new ItemStack(Items.FIREWORK_ROCKET, 32)), List.of());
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

    @Test
    void mendingReservesOnePointForRepairWithoutChangingActualDamage() {
        var mending = net.minecraft.data.registries.VanillaRegistries.createLookup()
                .lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.MENDING);
        var shield = shieldWithDurability(30);
        shield.enchant(mending, 1);
        assertEquals("29", SurvivalSupplies.shortages(backpack(shield), List.of()).get("shield_durability"));
        assertFalse(SurvivalSupplies.shortages(backpack(shield), List.of(shieldWithDurability(1)))
                .containsKey("shield_durability"));
        var wings = new ItemStack(Items.ELYTRA);
        wings.enchant(mending, 1);
        wings.setDamageValue(432 - 44);
        assertEquals("43/432", SurvivalSupplies.shortages(backpack(wings), List.of()).get("elytra_durability"));
        wings.setDamageValue(431);
        assertEquals("0/432", SurvivalSupplies.shortages(backpack(wings), List.of()).get("elytra_durability"));
        assertFalse(GearDurability.reserved(shieldWithDurability(1)));
        for (var item : List.of(Items.DIAMOND_PICKAXE, Items.DIAMOND_CHESTPLATE, Items.BOW, Items.SHIELD)) {
            var stack = new ItemStack(item);
            stack.enchant(mending, 1);
            stack.setDamageValue(stack.getMaxDamage() - 2);
            assertFalse(GearDurability.reserved(stack));
            stack.setDamageValue(stack.getMaxDamage() - 1);
            assertTrue(GearDurability.reserved(stack));
            assertFalse(com.strata.navigation.ToolSelection.isUsable(stack));
            assertEquals(1, stack.getMaxDamage() - stack.getDamageValue());
            var slot = item == Items.DIAMOND_CHESTPLATE ? net.minecraft.world.entity.EquipmentSlot.CHEST
                    : net.minecraft.world.entity.EquipmentSlot.MAINHAND;
            var fresh = new ItemStack(item);
            assertEquals(-1, GearReplacement.bestSpare(List.of(stack, stack.copy()), fresh, stack, slot, null));
            assertEquals(2, GearReplacement.bestSpare(List.of(stack, stack.copy(), fresh), fresh, stack, slot, null));
        }
    }

    @Test
    void stowingAvoidsSelectedSlotAndNeverOverwritesFullArmorStorage() {
        var items = new ArrayList<>(Collections.nCopies(36, ItemStack.EMPTY));
        var main = net.minecraft.world.entity.EquipmentSlot.MAINHAND;
        var chest = net.minecraft.world.entity.EquipmentSlot.CHEST;
        assertEquals(9, GearReplacement.storageSlot(items, 0, main));
        Collections.fill(items, new ItemStack(Items.COBBLESTONE));
        assertEquals(-1, GearReplacement.storageSlot(items, 0, chest));
        assertEquals(35, GearReplacement.storageSlot(items, 0, main));
        Collections.fill(items, new ItemStack(Items.STICK));
        assertEquals(35, GearReplacement.storageSlot(items, 0, main));
        items.set(1, ItemStack.EMPTY);
        assertEquals(1, GearReplacement.storageSlot(items, 0, chest));
    }

    @Test
    void rocketReserveRequiresElytraAndCountsOffhand() {
        var wings = new ItemStack(Items.ELYTRA);
        var rockets = new ItemStack(Items.FIREWORK_ROCKET, 31);
        String key = "firework_rockets";
        assertFalse(SurvivalSupplies.shortages(backpack(rockets), List.of()).containsKey(key));
        assertEquals("missing", SurvivalSupplies.shortages(backpack(wings), List.of()).get(key));
        var low = SurvivalSupplies.shortages(backpack(rockets), List.of(wings));
        assertEquals("31", low.get(key));
        assertEquals("Low firework rockets (31/32). Restock or repair when safe.",
                SurvivalSupplies.message(java.util.Map.of(key, low.get(key))));
        assertFalse(SurvivalSupplies.shortages(backpack(rockets),
                List.of(wings, new ItemStack(Items.FIREWORK_ROCKET)), low).containsKey(key));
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
