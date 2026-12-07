package com.strata.mixin;

import com.strata.api.NativeLuaEntries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.dwinovo.numen.api.agent.request.RuntimeState", remap = false)
abstract class NumenRuntimeStateMixin {
    @Inject(method = "xml", at = @At("RETURN"), cancellable = true)
    private void strata$boatTravelHint(CallbackInfoReturnable<String> callback) {
        callback.setReturnValue(NativeLuaEntries.updateReferences(callback.getReturnValue()));
    }
}
