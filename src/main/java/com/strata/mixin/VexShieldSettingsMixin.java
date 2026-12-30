package com.strata.mixin;

import com.strata.tactics.TacticalSettings;
import com.strata.tactics.VexBodyControl;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vexbot.bot.ai.ShieldController;

@Mixin(value = ShieldController.class, remap = false)
abstract class VexShieldSettingsMixin {

    @Shadow @Final private ServerPlayer bot;
    @Shadow public abstract void reset();

    // Numen Controls.apply already accounts for item use. Avoid stacking an attribute on the player.
    @Inject(method = "applySpeedPenalty", at = @At("HEAD"), cancellable = true)
    private void strata$nativeSlowdown(CallbackInfo ci) {
        if (bot instanceof com.dwinovo.numen.api.entity.NumenPlayer) ci.cancel();
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void strata$shieldEnabled(LivingEntity target, boolean shieldInOffhand, CallbackInfo callback) {
        VexBodyControl control = VexBodyControl.active();
        if (control != null && control.controls(bot) && !TacticalSettings.shieldEnabled()) {
            reset();
            callback.cancel();
        }
    }
}
