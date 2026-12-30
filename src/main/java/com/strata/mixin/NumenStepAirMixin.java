package com.strata.mixin;

import com.dwinovo.numen.pathing.plan.Breath;
import com.strata.navigation.SurvivalPolicy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "com.dwinovo.numen.pathing.drive.Step", remap = false)
abstract class NumenStepAirMixin {
    @Redirect(method = "breathless",
            at = @At(value = "INVOKE",
                    target = "Lcom/dwinovo/numen/pathing/plan/Breath;lasts(Lcom/dwinovo/numen/pathing/plan/"
                            + "Breath$Air;)Z"))
    private boolean strata$executionReserve(Breath breath, Breath.Air air) {
        return SurvivalPolicy.executionAir(air.lungs());
    }
}
