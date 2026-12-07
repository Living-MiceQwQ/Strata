package com.strata.mixin;

import com.strata.api.NativeLuaEntries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.dwinovo.numen.api.script.Modules", remap = false)
abstract class NumenLuaModulesMixin {
    @Inject(method = "textOf", at = @At("RETURN"), cancellable = true)
    private void strata$projectModule(String name, CallbackInfoReturnable<String> callback) {
        callback.setReturnValue(NativeLuaEntries.projectModule(name, callback.getReturnValue()));
    }
}
