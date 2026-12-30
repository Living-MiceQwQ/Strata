package com.strata.survival;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SuspiciousStewEffects;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SurvivalFoodTest {
    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void leastCommonOrdinaryFoodUsesTotalsAcrossStacks() {
        var inventory = List.of(new ItemStack(Items.COOKED_BEEF, 1), new ItemStack(Items.BREAD, 3),
                new ItemStack(Items.COOKED_BEEF, 5), new ItemStack(Items.ROTTEN_FLESH), new ItemStack(Items.GOLDEN_APPLE));

        assertEquals(1, SurvivalFood.select(inventory, 14, 0, false));
        assertEquals(-1, SurvivalFood.select(inventory, 20, 0, false));
    }

    @Test
    void recognizesChanceBasedDebuffsAndPerStackStewEffects() {
        var poisonStew = new ItemStack(Items.SUSPICIOUS_STEW);
        poisonStew.set(DataComponents.SUSPICIOUS_STEW_EFFECTS,
                new SuspiciousStewEffects(List.of(new SuspiciousStewEffects.Entry(MobEffects.POISON, 80))));
        var healthyStew = new ItemStack(Items.SUSPICIOUS_STEW);
        healthyStew.set(DataComponents.SUSPICIOUS_STEW_EFFECTS,
                new SuspiciousStewEffects(List.of(new SuspiciousStewEffects.Entry(MobEffects.REGENERATION, 80))));

        assertEquals(SurvivalFood.Kind.HARMFUL, SurvivalFood.kind(new ItemStack(Items.CHICKEN)));
        assertEquals(SurvivalFood.Kind.ORDINARY, SurvivalFood.kind(new ItemStack(Items.MUTTON)));
        assertEquals(1, SurvivalFood.select(List.of(poisonStew, healthyStew), 12, 0, false));
        assertEquals(0, SurvivalFood.reservePoints(poisonStew));
    }

    @Test
    void automaticMealsNeverPoisonAndOnlyUseRottenFleshAsALastResort() {
        var ordinaryFallback = new ItemStack(Items.ROTTEN_FLESH);
        var pufferfish = new ItemStack(Items.PUFFERFISH);
        var goldenApple = new ItemStack(Items.ENCHANTED_GOLDEN_APPLE);

        assertEquals(1, SurvivalFood.select(List.of(pufferfish, ordinaryFallback, goldenApple), 0, 0, true));
        assertEquals(-1, SurvivalFood.select(List.of(pufferfish, goldenApple), 12, 0, false));
        assertEquals(-1, SurvivalFood.select(List.of(pufferfish, goldenApple), 0, 0, true));
        assertEquals(-1, SurvivalFood.select(List.of(new ItemStack(Items.SPIDER_EYE)), 0, 0, true));
        assertEquals(-1, SurvivalFood.select(List.of(ordinaryFallback), 4, 0, false));
        assertEquals(1, SurvivalFood.select(List.of(ordinaryFallback, new ItemStack(Items.BREAD)), 0, 0, true));
        assertEquals(-1, SurvivalFood.select(List.of(goldenApple), 0, 0, true));
        assertEquals(0, SurvivalFood.reservePoints(goldenApple));
    }

    @Test
    void emergencyLowHpPrefersGoldenApplesEvenAtFullHunger() {
        var bread = new ItemStack(Items.BREAD, 8);
        var gapple = new ItemStack(Items.GOLDEN_APPLE, 2);
        var egapple = new ItemStack(Items.ENCHANTED_GOLDEN_APPLE, 1);

        assertEquals(1, SurvivalFood.select(List.of(bread, gapple, egapple), 20, 10, false, true));
        assertEquals(1, SurvivalFood.select(List.of(bread, egapple), 20, 10, false, true));
        // Non-emergency still never touches golden apples.
        assertEquals(0, SurvivalFood.select(List.of(bread, gapple, egapple), 10, 0, false, false));
    }
}
