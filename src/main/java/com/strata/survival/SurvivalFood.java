package com.strata.survival;

import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.item.component.SuspiciousStewEffects;
import net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class SurvivalFood {
    enum Kind { OTHER, RESERVED, ORDINARY, HARMFUL, TOXIC }

    private SurvivalFood() {}

    static Kind kind(ItemStack stack) {
        if (stack.isEmpty() || !stack.has(DataComponents.FOOD) || !stack.has(DataComponents.CONSUMABLE)) {
            return Kind.OTHER;
        }
        if (stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE)) {
            return Kind.RESERVED;
        }

        Kind kind = Kind.ORDINARY;
        Consumable consumable = stack.get(DataComponents.CONSUMABLE);
        for (var effect : consumable.onConsumeEffects()) {
            if (effect instanceof ApplyStatusEffectsConsumeEffect applied && applied.probability() > 0) {
                for (var status : applied.effects()) {
                    kind = stronger(kind, effectKind(status.getEffect()));
                }
            }
        }
        SuspiciousStewEffects stew = stack.get(DataComponents.SUSPICIOUS_STEW_EFFECTS);
        if (stew != null) {
            for (var effect : stew.effects()) {
                kind = stronger(kind, effectKind(effect.effect()));
            }
        }
        return kind;
    }

    private static Kind effectKind(Holder<MobEffect> effect) {
        if (effect.equals(MobEffects.POISON) || effect.equals(MobEffects.WITHER)
                || effect.equals(MobEffects.INSTANT_DAMAGE)) {
            return Kind.TOXIC;
        }
        return effect.value().getCategory() == MobEffectCategory.HARMFUL ? Kind.HARMFUL : Kind.ORDINARY;
    }

    private static Kind stronger(Kind first, Kind second) {
        return first.compareTo(second) >= 0 ? first : second;
    }

    private static boolean allowed(Kind kind, boolean starving) {
        return kind == Kind.ORDINARY || starving && kind == Kind.HARMFUL;
    }

    /** Vex still chooses its own golden apples and ranks the remaining safe candidates. */
    public static boolean safeToEat(NumenPlayer body, ItemStack stack) {
        Kind kind = kind(stack);
        if (kind == Kind.ORDINARY || kind == Kind.RESERVED) {
            return true;
        }
        if (!allowed(kind, IdleEatingTask.starvationCanHurt(body, body.getFoodData().getFoodLevel()))) {
            return false;
        }
        var inventory = body.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            Kind alternative = kind(inventory.getItem(slot));
            if (alternative == Kind.ORDINARY || alternative == Kind.RESERVED) {
                return false;
            }
        }
        return true;
    }

    public static boolean worthCollecting(ItemStack stack) {
        Kind k=kind(stack);
        return k==Kind.ORDINARY || k==Kind.RESERVED;
    }

    static double reservePoints(ItemStack stack) {
        if (kind(stack) != Kind.ORDINARY) {
            return 0;
        }
        FoodProperties food = stack.get(DataComponents.FOOD);
        return stack.getCount() * (food.nutrition() + 0.7 * food.saturation());
    }

    static int select(List<ItemStack> inventory, int hunger, float saturation, boolean starving) {
        return select(inventory, hunger, saturation, starving, false);
    }

    static int select(List<ItemStack> inventory, int hunger, float saturation, boolean starving, boolean emergency) {
        if (emergency) {
            int gapple = -1;
            int egapple = -1;
            for (int slot = 0; slot < inventory.size(); slot++) {
                ItemStack stack = inventory.get(slot);
                if (stack.is(Items.GOLDEN_APPLE) && gapple < 0) gapple = slot;
                else if (stack.is(Items.ENCHANTED_GOLDEN_APPLE) && egapple < 0) egapple = slot;
            }
            if (gapple >= 0) return gapple;
            if (egapple >= 0) return egapple;
        }
        Map<Item, Integer> ordinaryTotals = new HashMap<>();
        List<FoodSlot> ordinary = new ArrayList<>();
        List<FoodSlot> fallback = new ArrayList<>();
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack stack = inventory.get(slot);
            Kind kind = kind(stack);
            if (kind == Kind.ORDINARY) {
                ordinaryTotals.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
            if (!allowed(kind, starving)) {
                continue;
            }

            FoodProperties food = stack.get(DataComponents.FOOD);
            if (hunger >= 20 && (!food.canAlwaysEat() || food.saturation() <= 0 || saturation >= hunger)) {
                continue;
            }
            FoodSlot candidate = new FoodSlot(slot, stack, food, kind);
            if (kind == Kind.ORDINARY) {
                ordinary.add(candidate);
            } else if (hunger < 20 && food.nutrition() > 0) {
                fallback.add(candidate);
            }
        }

        if (!ordinaryTotals.isEmpty()) {
            return ordinary.stream()
                    .min(Comparator.<FoodSlot>comparingInt(slot -> ordinaryTotals.get(slot.stack().getItem()))
                            .thenComparingInt(slot -> slot.stack().getCount()))
                    .map(FoodSlot::slot).orElse(-1);
        }
        return fallback.stream()
                .min(Comparator.comparing(FoodSlot::kind)
                        .thenComparing(Comparator.comparingInt((FoodSlot slot) -> slot.food().nutrition()).reversed())
                        .thenComparing(Comparator.comparingDouble((FoodSlot slot) -> slot.food().saturation()).reversed()))
                .map(FoodSlot::slot).orElse(-1);
    }

    private record FoodSlot(int slot, ItemStack stack, FoodProperties food, Kind kind) {}
}
