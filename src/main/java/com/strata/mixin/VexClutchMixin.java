package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.bot.ai.WaterBucketClutchController;

@Mixin(value = WaterBucketClutchController.class, remap = false)
abstract class VexClutchMixin {
    @Shadow @Final private ServerPlayer bot;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void strata$useNumenClutch(CallbackInfoReturnable<Boolean> callback) {
        var control = com.strata.tactics.VexBodyControl.active();
        if (bot instanceof NumenPlayer && (control == null || !control.controls(bot) || !control.inCombat())) {
            callback.setReturnValue(false);
        }
    }
}
