package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.survival.SurvivalFood;
import net.minecraft.world.item.ItemStack;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.strata.tactics.TacticalSettings;
import com.strata.tactics.VexBodyControl;
import com.strata.tactics.VexDriver;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.bot.ai.HealingController;
import vexbot.util.BotCommands;

@Mixin(value = HealingController.class, remap = false)
abstract class VexHealingSettingsMixin {

    @Shadow @Final private ServerPlayer bot;
    @Shadow @Final private MinecraftServer server;
    @Shadow @Final private String botName;
    @Shadow public abstract void abortHealing();

    @WrapOperation(method = {"findBestRegularFood", "tickEating"}, at = @At(value = "INVOKE", remap = true,
            target = "Lvexbot/bot/ai/HealingController;isFoodItem(Lnet/minecraft/world/item/ItemStack;)Z"))
    private boolean strata$safeFood(ItemStack stack, Operation<Boolean> original) {
        return original.call(stack) && (!(bot instanceof NumenPlayer body) || SurvivalFood.safeToEat(body, stack));
    }

    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = "Lvexbot/EffectiveSettings;retreat()Z"))
    private boolean strata$useNumenFlee(boolean enabled) {
        var control = VexBodyControl.active();
        if (control != null && control.controls(bot) && control.inCombat())
            return Boolean.parseBoolean(System.getProperty("strata.vex.retreat.enabled", "true"));
        return enabled && !(bot instanceof NumenPlayer);
    }

    @WrapOperation(method = "tickAirHeal", at = @At(value = "INVOKE", remap = true,
            target = "Lvexbot/bot/ai/HealingController;fleeFrom(Lnet/minecraft/world/entity/LivingEntity;)V"))
    private void strata$waitForWindCharge(HealingController healing, LivingEntity target, Operation<Void> original) {
        var control = VexBodyControl.active();
        if (bot instanceof NumenPlayer && (control == null || !control.inCombat())) {
            BotCommands.stopMoving(server, botName);
        } else {
            original.call(healing, target);
        }
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void strata$healingEnabled(boolean inCombat, LivingEntity target, boolean crystalling,
                                       CallbackInfoReturnable<Boolean> callback) {
        VexBodyControl control = VexBodyControl.active();
        if (control!=null && !control.inCombat() && control.controls(bot) && bot instanceof NumenPlayer body && !body.isUsingItem()
                && com.strata.tactics.CombatEngagement.of(body).exposedToMelee(target)) {
            callback.setReturnValue(false);
            return;
        }
        if (control != null && control.controls(bot) && (!TacticalSettings.healingEnabled()
                || (target == null && bot instanceof NumenPlayer body && VexDriver.isStandbyOwner(body)))) {
            abortHealing();
            callback.setReturnValue(false);
        }
    }

    @Inject(method = {"canAirHeal", "airSmash"}, at = @At("HEAD"), cancellable = true)
    private void strata$numenOwnsRetreatMotion(LivingEntity target, CallbackInfoReturnable<Boolean> callback) {
        if (strata$handsOnly()) {
            callback.setReturnValue(false);
        }
    }

    @Inject(method = {"tickRetreat", "tickAirHeal"}, at = @At("HEAD"), cancellable = true)
    private void strata$keepNumenSteering(LivingEntity target, CallbackInfo callback) {
        if (strata$handsOnly()) {
            callback.cancel();
        }
    }

    @Inject(method = "clearSprint", at = @At("HEAD"), cancellable = true)
    private void strata$keepNumenSprinting(CallbackInfo callback) {
        if (strata$handsOnly()) {
            callback.cancel();
        }
    }

    private boolean strata$handsOnly() {
        VexBodyControl control = VexBodyControl.active();
        return control != null && control.controls(bot) && control.handsOnly();
    }
}
