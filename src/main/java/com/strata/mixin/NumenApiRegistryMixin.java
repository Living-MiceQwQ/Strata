package com.strata.mixin;

import com.dwinovo.numen.api.sdk.ApiFunction;
import com.dwinovo.numen.api.sdk.ApiRegistry;
import com.strata.api.NativeLuaEntries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Objects;

@Mixin(value = ApiRegistry.class, remap = false)
abstract class NumenApiRegistryMixin {
    @Inject(method = "groups", at = @At("RETURN"), cancellable = true)
    private static void strata$exposedGroups(CallbackInfoReturnable<List<ApiRegistry.Group>> callback) {
        callback.setReturnValue(callback.getReturnValue().stream().map(NativeLuaEntries::exposed)
                .filter(Objects::nonNull).toList());
    }

    @Inject(method = "group", at = @At("RETURN"), cancellable = true)
    private static void strata$exposedGroup(String name, CallbackInfoReturnable<ApiRegistry.Group> callback) {
        callback.setReturnValue(NativeLuaEntries.exposed(callback.getReturnValue()));
    }

    @Inject(method = "function", at = @At("HEAD"), cancellable = true)
    private static void strata$rejectRetiredFunction(String name, CallbackInfoReturnable<ApiFunction> callback) {
        if (NativeLuaEntries.retired(name)) {
            callback.setReturnValue(null);
        }
    }
}
