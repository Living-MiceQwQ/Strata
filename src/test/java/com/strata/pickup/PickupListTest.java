package com.strata.pickup;

import com.mojang.serialization.JsonOps;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PickupListTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void defaultInventoryIncludesOverlappingCropsAndFoodAsWellAsRawAndRefinedMaterials() {
        var list = new PickupList();
        for (var item : List.of(Items.OAK_LOG, Items.CRIMSON_STEM, Items.WARPED_STEM, Items.WHITE_WOOL,
                Items.NETHER_QUARTZ_ORE, Items.DEEPSLATE_COAL_ORE, Items.RAW_GOLD, Items.COPPER_INGOT,
                Items.NETHERITE_INGOT, Items.GOLD_NUGGET, Items.GLOWSTONE_DUST, Items.ANCIENT_DEBRIS,
                Items.WHEAT, Items.CARROT, Items.BEETROOT_SEEDS, Items.SUGAR_CANE, Items.BREAD, Items.COD,
                Items.COOKED_SALMON, Items.BOW, Items.CROSSBOW, Items.TIPPED_ARROW, Items.SPECTRAL_ARROW,
                Items.ENDER_PEARL, Items.GHAST_TEAR, Items.STRING, Items.GUNPOWDER, Items.BREEZE_ROD,
                Items.SLIME_BALL, Items.SHULKER_SHELL, Items.TOTEM_OF_UNDYING, Items.NETHER_STAR)) {
            assertTrue(list.rule(item).wants(0), item::toString);
        }
        assertFalse(list.rule(Items.COBBLESTONE).wants(0));
    }

    @Test
    void companionOverridesSurviveReloadWithoutAffectingOtherCompanions() {
        var first = new PickupList();
        first.set(Items.COBBLESTONE, 16, 40);
        first.remove(Items.BREAD);
        var stored = PickupList.CODEC.encodeStart(JsonOps.INSTANCE, first).getOrThrow();
        var reloaded = PickupList.CODEC.parse(JsonOps.INSTANCE, stored).getOrThrow();
        var other = new PickupList();
        assertTrue(reloaded.rule(Items.COBBLESTONE).wants(15));
        assertFalse(reloaded.rule(Items.COBBLESTONE).wants(16));
        assertEquals(40, reloaded.rule(Items.COBBLESTONE).priority());
        assertFalse(reloaded.rule(Items.BREAD).wants(0));
        assertTrue(other.rule(Items.BREAD).wants(0));
        assertFalse(other.rule(Items.COBBLESTONE).wants(0));
        reloaded.reset();
        assertTrue(reloaded.rule(Items.BREAD).wants(0));
    }

    @Test
    void targetedDropsBypassNeedsAndIncidentalDropsRespectThem() {
        UUID bot = UUID.randomUUID();
        var own = PickupOrigin.earned(bot);
        var other = PickupOrigin.earned(UUID.randomUUID());
        var discarded = PickupOrigin.discarded(bot);
        assertTrue(other.pursue(bot, 64, true));
        assertFalse(other.pursue(bot, 64.01, true));
        assertTrue(own.pursue(bot, 400, true));
        assertFalse(own.pursue(bot, 400, false));
        var direct = PickupOrigin.requested(bot);
        assertTrue(direct.pursue(bot, 100000, false));
        assertFalse(direct.pursue(UUID.randomUUID(), 1, false));
        assertFalse(direct.canMerge(own));
        assertFalse(discarded.pursue(bot, 1, true));
        assertFalse(discarded.canMerge(own));
        assertTrue(own.canMerge(PickupOrigin.earned(bot)));
        assertTrue(discarded.pursue(UUID.randomUUID(), 1, true));
    }

    @Test
    void approvalBoundaryIsStrictlyOverFifteenSeconds() {
        assertFalse(PickupDecisions.expensive(300));
        assertTrue(PickupDecisions.expensive(300.1));
    }

    @Test
    void detoursConsiderQuantityThenPriorityAndDistance() {
        var needs = new PickupList();
        needs.set(Items.BREAD, 12, 8);
        var stack = new ItemStack(Items.BREAD);
        var inv = List.of(new ItemStack(Items.BREAD, 8), new ItemStack(Items.BREAD, 4));
        assertFalse(needs.wants(stack, inv));
        assertTrue(needs.wants(stack, inv.subList(0, 1)));
        assertTrue(needs.rule(Items.BREAD).prefer(64, needs.rule(Items.COD), 1));
        assertFalse(needs.rule(Items.BREAD).prefer(64, needs.rule(Items.BREAD), 1));
    }
}
