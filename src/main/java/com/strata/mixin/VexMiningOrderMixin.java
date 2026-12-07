package com.strata.mixin;

import com.strata.tactics.VexBodyControl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.march.TeamMine;

@Mixin(value = TeamMine.class, remap = false)
abstract class VexMiningOrderMixin {

    @Inject(method = "forBot", at = @At("HEAD"), cancellable = true)
    private static void strata$miningOrder(String name, CallbackInfoReturnable<TeamMine.Job> callback) {
        VexBodyControl control = VexBodyControl.active();
        if (control != null && control.controls(name) && control.miningOrder() != null) {
            callback.setReturnValue(control.miningOrder());
        }
    }
}
