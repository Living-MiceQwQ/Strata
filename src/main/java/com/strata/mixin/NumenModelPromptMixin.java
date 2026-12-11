package com.strata.mixin;

import com.dwinovo.numen.api.agent.tool.ScriptTool;
import com.strata.api.NativeLuaEntries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ScriptTool.class, remap = false)
abstract class NumenModelPromptMixin {
    @Inject(method = "description", at = @At("RETURN"), cancellable = true)
    private void strata$combatExample(CallbackInfoReturnable<String> callback) {
        callback.setReturnValue(NativeLuaEntries.updateModelReferences(callback.getReturnValue()));
    }
}
