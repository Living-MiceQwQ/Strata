package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.nav.CompanionPorts;
import com.dwinovo.numen.pathing.plan.Threats;
import com.strata.navigation.ThreatField;
import java.util.Set;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = CompanionPorts.class, remap = false)
abstract class NumenRoutesMixin {
    @Inject(method = "dangers", at = @At("HEAD"), cancellable = true)
    private static void strata$default(NumenPlayer b, CallbackInfoReturnable<Threats> result) {
        result.setReturnValue(new ThreatField.Port(b, com.strata.body.BodySchedule.of(b).combat(), Set.of(),Set.of()));
    }

    @ModifyVariable(method = "navigator", at = @At("HEAD"), argsOnly = true)
    private static Threats strata$enhance(Threats threats,
            @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) NumenPlayer b) {
        return threats instanceof ThreatField.Port ? threats : CompanionPorts.dangers(b);
    }
}
