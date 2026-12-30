package com.strata.tactics;

import com.dwinovo.numen.act.Ballistics;
import com.dwinovo.numen.api.combat.Aim;
import com.dwinovo.numen.api.combat.Flight;
import com.dwinovo.numen.api.combat.RangedWeapon;
import com.dwinovo.numen.api.combat.RangedWeapons;
import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ChargedProjectiles;
import vexbot.EffectiveSettings;
import vexbot.bot.ai.WeaponSelector;
import vexbot.bot.ai.WeaponSelector.WeaponType;

/** Inventory and hit boxes that native Vex's living-target controller cannot see. */
final class RangedSupport {
    private static final double FULL_DRAW_SPEED = 3.0;

    private RangedSupport() {}

    static int available(NumenPlayer body) {
        if (!enabled(body)) {
            return -1;
        }
        if (usable(body, body.getMainHandItem())) {
            return body.getInventory().getSelectedSlot();
        }
        var inventory = body.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            if (usable(body, inventory.getItem(slot))) {
                return slot;
            }
        }
        return -1;
    }

    static Aim assistedShot(NumenPlayer body, net.minecraft.world.entity.LivingEntity target) {
        var stack = body.getMainHandItem();
        return shot(body,target,stack);
    }

    static double effectiveRange(NumenPlayer body, ItemStack stack) {
        var weapon = RangedWeapons.of(stack).orElse(null);
        double nativeRange = weapon == null ? 0.0 : weapon.handling(body, stack).maxRange();
        return Math.max(nativeRange, RangedTactics.MAX_BOW_RANGE);
    }

    static boolean canShoot(NumenPlayer body, net.minecraft.world.entity.LivingEntity target) {
        int slot = available(body);
        if (slot < 0) return false;
        return shot(body, target, body.getInventory().getItem(slot)) != null;
    }

    static Aim shot(NumenPlayer body, net.minecraft.world.entity.LivingEntity target, ItemStack stack) {
        var weapon = RangedWeapons.of(stack).orElse(null);
        if (weapon == null || !usable(body, stack)) {
            return null;
        }
        Flight flight = weapon.flight(body, stack);
        if (WeaponSelector.getType(stack) == WeaponType.BOW && flight instanceof Flight.Arc arc) {
            float power = body.isUsingItem() && body.getUseItem() == stack
                    ? net.minecraft.world.item.BowItem.getPowerForTime(body.getTicksUsingItem()) : 1f;
            if (power < 0.1f) return null;
            flight = new Flight.Arc(FULL_DRAW_SPEED * power, arc.gravity(), arc.drag(),
                    arc.hitboxRadius(), arc.copiesShooterVelocity());
        }
        double range = effectiveRange(body, stack);
        if (!(target instanceof EnderDragon dragon))
            return Ballistics.findShot(body.level(), body, target, flight, range);
        // The dragon itself is not pickable. Only the parts can intercept an arrow.
        for (Entity part : dragon.getSubEntities()) {
            Aim aim = Ballistics.findShot(body.level(), body, part, flight, range);
            if (aim != null) {
                return aim;
            }
        }
        return null;
    }

    static boolean enabled(NumenPlayer body) {
        return TacticalSettings.rangedEnabled() && EffectiveSettings.of(body.getScoreboardName()).useBows();
    }

    static boolean usable(NumenPlayer body, ItemStack stack) {
        WeaponType type = WeaponSelector.getType(stack);
        if (type != WeaponType.BOW && type != WeaponType.CROSSBOW) {
            return false;
        }
        RangedWeapon weapon = RangedWeapons.of(stack).orElse(null);
        if (weapon == null || weapon.readiness(body, stack) == RangedWeapon.Readiness.EMPTY) {
            return false;
        }
        ChargedProjectiles loaded = stack.getOrDefault(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY);
        return loaded.isEmpty() ? body.getProjectile(stack).is(ItemTags.ARROWS)
                : loaded.getItems().stream().allMatch(projectile -> projectile.is(ItemTags.ARROWS));
    }
}
