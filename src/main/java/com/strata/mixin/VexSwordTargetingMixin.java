package com.strata.mixin;

import com.strata.tactics.VexBodyControl;
import com.strata.tactics.VexTargeting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.EffectiveSettings;
import vexbot.bot.ai.SwordPvpController;

@Mixin(value = SwordPvpController.class, remap = false)
abstract class VexSwordTargetingMixin {

    @Shadow @Final private ServerPlayer bot;

    @Inject(method = "findTarget", at = @At("HEAD"), cancellable = true)
    private void strata$targetForOwnedTick(CallbackInfoReturnable<LivingEntity> callback) {
        VexBodyControl control = VexBodyControl.active();
        if (control != null && control.controls(bot) && !control.usesNativeOrders()) {
            callback.setReturnValue(control.target());
        }
    }

    @Inject(method = "findTarget", at = @At("RETURN"), cancellable = true)
    private void strata$checkNativeTarget(CallbackInfoReturnable<LivingEntity> callback) {
        VexBodyControl control = VexBodyControl.active();
        if (control != null && control.controls(bot) && control.usesNativeOrders()) {
            callback.setReturnValue(control.acceptNativeTarget(callback.getReturnValue()));
        }
    }

    @Redirect(method = "findAutoTarget", at = @At(value = "INVOKE", target = "Lvexbot/EffectiveSettings;targetMobs()Z"))
    private boolean strata$searchForThreats(EffectiveSettings settings) {
        return VexTargeting.selectingForNumen() || settings.targetMobs();
    }

    @Redirect(method = "findAutoTarget", at = @At(value = "INVOKE", target = "Lvexbot/EffectiveSettings;targetPlayers()Z"))
    private boolean strata$players(EffectiveSettings settings) {
        return !VexTargeting.selectingForNumen() && settings.targetPlayers();
    }

    @Redirect(method = "findAutoTarget", at = @At(value = "INVOKE", target = "Lvexbot/EffectiveSettings;targetBots()Z"))
    private boolean strata$bots(EffectiveSettings settings) {
        return !VexTargeting.selectingForNumen() && settings.targetBots();
    }

    @ModifyConstant(method = "findAutoTarget", constant = @Constant(doubleValue = 64.0))
    private double strata$limitScan(double radius) {
        return VexTargeting.selectingForNumen() ? VexTargeting.SCAN_RADIUS : radius;
    }

    @Inject(method = "lambda$findAutoTarget$3", at = @At("RETURN"), cancellable = true)
    private static void strata$admitMob(Mob mob, CallbackInfoReturnable<Boolean> callback) {
        if (callback.getReturnValue() && !VexTargeting.permitsMob(mob)) {
            callback.setReturnValue(false);
        }
    }
}
