package com.strata.mixin;

import com.strata.tactics.VexBodyControl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.wander.WanderAreas;

@Mixin(value = WanderAreas.class, remap = false)
abstract class VexWanderOrderMixin {

    @Inject(method = "get", at = @At("HEAD"), cancellable = true)
    private static void strata$wanderingArea(String name, CallbackInfoReturnable<WanderAreas.Area> callback) {
        VexBodyControl control = VexBodyControl.active();
        if (control != null && control.controls(name) && control.wanderArea() != null) {
            callback.setReturnValue(control.wanderArea());
        }
    }
}
