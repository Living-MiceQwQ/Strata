package com.strata.mixin;

import com.strata.tactics.VexBodyControl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.bot.BotManager;

@Mixin(value = BotManager.class, remap = false)
abstract class VexBotOrdersMixin {

    @Inject(method = "resolveCanonicalBotName", at = @At("HEAD"), cancellable = true)
    private static void strata$resolveOwnedName(String name, CallbackInfoReturnable<String> callback) {
        VexBodyControl control = VexBodyControl.active();
        if (control != null && control.controls(name)) {
            callback.setReturnValue(name);
        }
    }
}
