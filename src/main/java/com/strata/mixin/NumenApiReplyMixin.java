package com.strata.mixin;

import com.dwinovo.numen.script.ApiReply;
import com.strata.api.NativeLuaEntries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(value = ApiReply.class, remap = false)
abstract class NumenApiReplyMixin {
    @ModifyVariable(method = "error", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static String strata$canonicalMessage(String message) {
        return NativeLuaEntries.updateModelReferences(message);
    }

    @ModifyVariable(method = "error", at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private static String strata$canonicalHint(String hint) {
        return NativeLuaEntries.updateModelReferences(hint);
    }
}
