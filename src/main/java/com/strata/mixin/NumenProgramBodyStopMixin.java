package com.strata.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(targets = "com.dwinovo.numen.api.program.ServerPrograms", remap = false)
abstract class NumenProgramBodyStopMixin {
    @ModifyArg(method = "stop", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/api/agent/loop/Program;cancel(Z)V"))
    private static boolean strata$reportBodyGone(boolean stopBody) {
        return true;
    }
}
