package com.strata.mixin;

import com.dwinovo.numen.api.sdk.ApiDocs;
import com.strata.api.NativeLuaEntries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ApiDocs.class, remap = false)
abstract class NumenApiDocsMixin {
    @Inject(method = {"index", "help", "stubs"}, at = @At("RETURN"), cancellable = true)
    private static void strata$updateExamples(CallbackInfoReturnable<String> callback) {
        callback.setReturnValue(NativeLuaEntries.updateReferences(callback.getReturnValue()));
    }
}
