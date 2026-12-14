package com.strata.mixin;

import com.strata.tactics.VexBodyControl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.EffectiveSettings;

@Mixin(value = EffectiveSettings.class, remap = false)
abstract class VexPickupMixin {
    @Inject(method = "pickupLoot", at = @At("HEAD"), cancellable = true)
    private void strata$letNeedsChooseDrops(CallbackInfoReturnable<Boolean> callback) {
        if (VexBodyControl.active() != null) callback.setReturnValue(false);
    }
}
