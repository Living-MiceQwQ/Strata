package com.strata.mixin;

import com.strata.api.NativeLuaEntries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.dwinovo.numen.api.agent.request.SystemPromptComposer", remap = false)
abstract class NumenSystemPromptMixin {
    @Inject(method = "core", at = @At("RETURN"), cancellable = true)
    private static void strata$canonicalActions(CallbackInfoReturnable<String> callback) {
        callback.setReturnValue(NativeLuaEntries.updateReferences(callback.getReturnValue()));
    }
}
