package com.strata.mixin;

import com.dwinovo.numen.api.agent.request.RuntimeState;
import com.strata.agent.Abilities;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.UUID;

@Mixin(value = RuntimeState.class, remap = false)
abstract class AbilityRuntimeMixin {
    @Shadow @Final private UUID entityUuid;
    @Inject(method = {"inventoryXml", "effectsXml", "nearbyXml", "ridingXml"}, at = @At("HEAD"), cancellable = true)
    private void strata$compact(CallbackInfoReturnable<String> ci) {
        var snapshot = Abilities.get(entityUuid);
        if (snapshot != null && snapshot.creative()) ci.setReturnValue("");
    }
}
