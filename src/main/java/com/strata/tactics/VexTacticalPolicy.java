package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.Optional;

/**
 * Vex behavior selection kept as a cheap, deterministic policy. It does not drive the body.
 * The selected mode is executed by {@link VexCombatTask} through the single BodyPort.
 */
final class VexTacticalPolicy {

    private static final double HEAL_AT = 0.45;
    private static final double SHIELD_AT = 0.70;
    private static final double RANGED_DISTANCE = 5.0;

    private VexTacticalPolicy() {}

    static VexTacticalMode choose(NumenPlayer body, LivingEntity target) {
        double health = body.getMaxHealth() <= 0.0f ? 1.0 : body.getHealth() / body.getMaxHealth();
        Optional<Item> food = TacticalSettings.healingEnabled() ? VexLoadout.healingItem(body) : Optional.empty();
        return chooseMode(health, body.getFoodData().getFoodLevel(), food.isPresent(),
                food.filter(VexTacticalPolicy::isAlwaysEat).isPresent(),
                TacticalSettings.shieldEnabled() && VexLoadout.carries(body, Items.SHIELD),
                TacticalSettings.rangedEnabled() && VexLoadout.rangedItem(body).isPresent(),
                target instanceof Monster || target instanceof Player, body.distanceTo(target));
    }

    static VexTacticalMode chooseMode(double health, int foodLevel, boolean hasFood, boolean hasAlwaysEat,
                                      boolean hasShield, boolean hasRanged, boolean shieldThreat, double distance) {
        if (health <= HEAL_AT && hasFood && (foodLevel < 20 || hasAlwaysEat)) {
            return VexTacticalMode.HEAL;
        }
        if (shieldThreat && health <= SHIELD_AT && hasShield) {
            return VexTacticalMode.SHIELD;
        }
        if (distance >= RANGED_DISTANCE && hasRanged) {
            return VexTacticalMode.RANGED;
        }
        return VexTacticalMode.MELEE;
    }

    private static boolean isAlwaysEat(Item item) {
        return item == Items.GOLDEN_APPLE || item == Items.ENCHANTED_GOLDEN_APPLE;
    }

    static boolean shouldRetreat(NumenPlayer body) {
        return body.getMaxHealth() > 0.0f && body.getHealth() / body.getMaxHealth() <= 0.25;
    }
}
