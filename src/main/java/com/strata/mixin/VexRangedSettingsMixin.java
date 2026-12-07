package com.strata.mixin;

import com.strata.tactics.TacticalSettings;
import com.strata.tactics.VexBodyControl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.EffectiveSettings;

@Mixin(value = EffectiveSettings.class, remap = false)
abstract class VexRangedSettingsMixin {

    @Inject(method = "useBows", at = @At("HEAD"), cancellable = true)
    private void strata$useBows(CallbackInfoReturnable<Boolean> callback) {
        if (VexBodyControl.active() != null && !TacticalSettings.rangedEnabled()) {
            callback.setReturnValue(false);
        }
    }
}
