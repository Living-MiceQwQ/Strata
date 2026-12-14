package com.strata.mixin;

import com.dwinovo.numen.pathing.api.Outcome;
import com.dwinovo.numen.pathing.search.Route;
import com.llamalad7.mixinextras.sugar.Local;
import com.strata.navigation.SwimStop;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.dwinovo.numen.pathing.api.Diagnosis", remap = false)
abstract class NumenDiveRouteMixin {
    // Preserve the unlimited-air witness, never execute it directly.
    @Inject(method = "breathless", at = @At(value = "RETURN", ordinal = 1))
    private static void strata$witness(CallbackInfoReturnable<Outcome> result, @Local Route route) {
        if (result.getReturnValue() instanceof Outcome.Breathless dive) SwimStop.remember(dive, route);
    }
}
