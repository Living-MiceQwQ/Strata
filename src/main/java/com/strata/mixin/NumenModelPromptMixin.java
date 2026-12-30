package com.strata.mixin;

import com.dwinovo.numen.api.agent.tool.ScriptTool;
import com.strata.agent.StrataPrompts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ScriptTool.class, remap = false)
abstract class NumenModelPromptMixin {
    @Inject(method = "description", at = @At("HEAD"), cancellable = true)
    private void strata$slimDescription(CallbackInfoReturnable<String> callback) {
        callback.setReturnValue(StrataPrompts.scriptToolDescription());
    }
}
