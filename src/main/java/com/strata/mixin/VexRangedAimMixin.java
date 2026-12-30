package com.strata.mixin;

import com.dwinovo.numen.api.combat.Aim;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.tactics.VexBodyControl;
import com.strata.tactics.CombatTargets;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import com.strata.tactics.ShellShot;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.bot.ai.RangedController;

@Mixin(value = RangedController.class, remap = false)
abstract class VexRangedAimMixin {
    @Shadow @Final private ServerPlayer bot;

    @org.spongepowered.asm.mixin.injection.ModifyConstant(method = "tick",
            constant = @org.spongepowered.asm.mixin.injection.Constant(doubleValue = 35.0d))
    private double strata$extendBowRange(double original) {
        VexBodyControl control = VexBodyControl.active();
        if (control != null && control.controls(bot)) {
            return com.strata.tactics.RangedTactics.MAX_BOW_RANGE;
        }
        return original;
    }

    @Inject(method = "aimAtTarget", at = @At("HEAD"), cancellable = true)
    private void strata$assistAim(LivingEntity target, CallbackInfo callback) {
        Aim aim = strata$shotAim(target);
        if (aim != null && bot instanceof NumenPlayer body) {
            body.look().at(aim.lookPoint());
            callback.cancel();
        }
    }

    @Inject(method = "tickCrossbow", at = @At("HEAD"), cancellable = true)
    private void strata$recordIntent(LivingEntity target, CallbackInfoReturnable<Boolean> callback) {
        var control = VexBodyControl.active();
        if (control == null || !control.controls(bot) || !(bot instanceof NumenPlayer body)) return;
        if (CombatTargets.of(target) == CombatTargets.HOLD) {
            // Vex decrements cooldown inside tickCrossbow. Keep that clock running
            // for a loaded bolt. isFacingTarget below prevents premature release.
            if (!net.minecraft.world.item.CrossbowItem.isCharged(body.getMainHandItem()))
                callback.setReturnValue(false);
            return;
        }
        ShellShot.of(body).aimingCrossbow(target);
    }

    // Let native draw ticks advance during a shell wait, without releasing the arrow.
    @Inject(method = "isFacingTarget", at = @At("HEAD"), cancellable = true)
    private void strata$closedShell(LivingEntity target, float tolerance, CallbackInfoReturnable<Boolean> callback) {
        var control = VexBodyControl.active();
        if (control != null && control.controls(bot) && CombatTargets.of(target) == CombatTargets.HOLD)
            callback.setReturnValue(false);
    }

    @Unique
    private Aim strata$shotAim(LivingEntity target) {
        VexBodyControl control = VexBodyControl.active();
        return control == null ? null : control.shotAim(bot, target);
    }
}
