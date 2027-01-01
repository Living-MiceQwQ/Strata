package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.strata.survival.GearDurability;
import com.strata.tactics.CombatEngagement;
import com.strata.tactics.VexTargeting;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
abstract class VexSpearMixin {
    // Kinetic hits also happen during vanilla item ticks, outside VexBodyControl.run.
    @Inject(method = "stabAttack", at = @At("HEAD"), cancellable = true)
    private void strata$checkStab(EquipmentSlot slot, Entity target, float damage, boolean knockback,
                                  boolean dismount, boolean hurt, CallbackInfoReturnable<Boolean> result) {
        if (!((Object)this instanceof NumenPlayer body)) return;
        if (GearDurability.protectedItem(body, body.getItemBySlot(slot))
                || target instanceof LivingEntity living && !VexTargeting.admits(body, living, true)
                || !Permission.judge(body, Action.attack(target)).allowed()) {
            result.setReturnValue(false);
            return;
        }
        String opponent = CombatEngagement.of(body).activeTarget();
        if (target instanceof LivingEntity && !opponent.isEmpty() && !opponent.equals(target.getStringUUID()))
            result.setReturnValue(false);
    }
}
