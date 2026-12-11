package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.bot.ai.FireEscapeController;

@Mixin(value = FireEscapeController.class, remap = false)
abstract class VexFireEscapeMixin {
    @Shadow @Final private ServerPlayer bot;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void strata$useBodyFireReflex(CallbackInfoReturnable<Boolean> callback) {
        if (bot instanceof NumenPlayer) {
            callback.setReturnValue(false);
        }
    }
}
