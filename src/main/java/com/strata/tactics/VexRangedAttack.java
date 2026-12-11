package com.strata.tactics;

import com.dwinovo.numen.act.Ballistics;
import com.dwinovo.numen.api.combat.Aim;
import com.dwinovo.numen.api.combat.Flight;
import com.dwinovo.numen.api.combat.RangedWeapon;
import com.dwinovo.numen.api.combat.RangedWeapons;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.body.BodyAction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ChargedProjectiles;
import vexbot.EffectiveSettings;
import vexbot.bot.ai.RangedController;
import vexbot.bot.ai.WeaponSelector;
import vexbot.bot.ai.WeaponSelector.WeaponType;

/** Lets Vex draw and fire when Numen has found a clear trajectory. */
final class VexRangedAttack {
    private static final double FULL_DRAW_SPEED = 3.0;

    private record Shot(int slot, ItemStack stack, WeaponType type, Aim aim) {}

    private final NumenPlayer body;
    private final RangedController controller;
    private long impactAt = Long.MIN_VALUE;

    VexRangedAttack(NumenPlayer body) {
        this.body = body;
        this.controller = new RangedController(body);
    }

    /** Returns null when there is no usable shot and no projectile still on its way. */
    BodyAction tick(LivingEntity target, VexDriver vex) {
        Shot shot = selectShot(target);
        if (shot == null) {
            stop();
            return body.level().getGameTime() <= impactAt ? BodyAction.progress("Waiting for the projectile") : null;
        }
        if (body.getInventory().getSelectedSlot() != shot.slot()) {
            controller.cancelDraw();
            body.hotbar().hold(shot.slot());
        }
        if (!ItemStack.isSameItemSameComponents(body.getMainHandItem(), shot.stack())) {
            return BodyAction.serverRefused("Could not hold the ranged weapon");
        }
        return vex.run(target, () -> fire(target, shot));
    }

    void stop() {
        controller.cancelDraw();
    }

    private Shot selectShot(LivingEntity target) {
        if (target instanceof EnderMan || !enabled(body) || body.distanceTo(target) > RangedController.MAX_RANGE) {
            return null;
        }
        var inventory = body.getInventory();
        int held = inventory.getSelectedSlot();
        Shot current = shotAt(target, held, inventory.getItem(held));
        if (current != null) {
            return current;
        }
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            if (slot != held) {
                Shot shot = shotAt(target, slot, inventory.getItem(slot));
                if (shot != null) {
                    return shot;
                }
            }
        }
        return null;
    }

    private Shot shotAt(LivingEntity target, int slot, ItemStack stack) {
        if (!usable(body, stack)) {
            return null;
        }
        WeaponType type = WeaponSelector.getType(stack);
        RangedWeapon weapon = RangedWeapons.of(stack).orElseThrow();
        Flight flight = weapon.flight(body, stack);
        // Numen's bow plan starts with a partial draw. Vex releases a full draw.
        if (type == WeaponType.BOW && flight instanceof Flight.Arc arc) {
            flight = new Flight.Arc(FULL_DRAW_SPEED, arc.gravity(), arc.drag(),
                    arc.hitboxRadius(), arc.copiesShooterVelocity());
        }
        Aim aim = Ballistics.findShot(body.level(), body, target, flight, weapon.handling(body, stack).maxRange());
        return aim == null ? null : new Shot(slot, stack, type, aim);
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

    private void fire(LivingEntity target, Shot shot) {
        boolean drawing = body.isUsingItem();
        boolean charged = CrossbowItem.isCharged(body.getMainHandItem());
        VexBodyControl.active().aimShot(shot.aim());
        controller.tick(target, shot.type());
        boolean released = shot.type() == WeaponType.BOW ? drawing && !body.isUsingItem()
                : charged && !CrossbowItem.isCharged(body.getMainHandItem());
        if (released) {
            impactAt = body.level().getGameTime() + (long) Math.ceil(shot.aim().travelTicks()) + 2;
        }
    }
}
