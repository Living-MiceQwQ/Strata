package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.tactics.VexBodyControl;
import com.strata.tactics.CombatTargets;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import com.strata.tactics.ShellShot;
import com.strata.tactics.BowRelease;
import com.strata.tactics.VexOrderTask;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Constant;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.bot.ai.RangedController;

@Mixin(value = RangedController.class, remap = false)
abstract class VexRangedAimMixin {
    @Shadow @Final private ServerPlayer bot;

    @Shadow public abstract void cancelDraw();

    @Unique
    private BowRelease strata$bow(LivingEntity target) {
        var control = VexBodyControl.active();
        return control != null && control.controls(bot) && bot instanceof NumenPlayer b
                ? VexOrderTask.bow(b,target) : null;
    }

    @Inject(method = "tickBow", at = @At("HEAD"), cancellable = true)
    private void strata$avoidWall(LivingEntity target, CallbackInfoReturnable<Boolean> callback) {
        var bow = strata$bow(target);
        if (bow != null && bow.blocked((NumenPlayer) bot,target) && !bot.isUsingItem())
            callback.setReturnValue(false);
    }

    @ModifyConstant(method = "tickBow", constant = @Constant(intValue = 20))
    private int strata$drawTime(int original, LivingEntity target) {
        var bow = strata$bow(target);
        if (bow == null) return original;
        return bow.threshold((NumenPlayer)bot,original);
    }

    @ModifyExpressionValue(method = "tickBow", at = @At(value = "INVOKE",
            target = "Lvexbot/bot/ai/RangedController;isFacingTarget(Lnet/minecraft/world/entity/LivingEntity;F)Z",
            remap = true))
    private boolean strata$release(boolean facing, LivingEntity target) {
        if (!facing) return false;
        var bow = strata$bow(target);
        if (bow == null) return true;
        var decision = bow.check((NumenPlayer)bot,target);
        if (decision == BowRelease.Decision.CANCEL) cancelDraw();
        return decision == BowRelease.Decision.FIRE;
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
}
