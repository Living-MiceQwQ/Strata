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

    static Aim dragonShot(NumenPlayer body, EnderDragon dragon) {
        var stack = body.getMainHandItem();
        var weapon = RangedWeapons.of(stack).orElse(null);
        if (weapon == null || !usable(body, stack)) {
            return null;
        }
        Flight flight = weapon.flight(body, stack);
        if (WeaponSelector.getType(stack) == WeaponType.BOW && flight instanceof Flight.Arc arc) {
            flight = new Flight.Arc(FULL_DRAW_SPEED, arc.gravity(), arc.drag(),
                    arc.hitboxRadius(), arc.copiesShooterVelocity());
        }
        // The dragon itself is not pickable. Only the parts can intercept an arrow.
        for (Entity part : dragon.getSubEntities()) {
            Aim aim = Ballistics.findShot(body.level(), body, part, flight, weapon.handling(body, stack).maxRange());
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
