package com.strata.mixin;

import com.dwinovo.numen.api.sdk.Call;
import com.strata.api.NativeLuaEntries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(value = Call.class, remap = false)
abstract class NumenApiCallMixin {
    @ModifyVariable(method = "of(Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/String;", at = @At("HEAD"),
            argsOnly = true, ordinal = 0)
    private static String strata$canonicalSuggestedCall(String name) {
        return NativeLuaEntries.updateReferences(name);
    }
}
