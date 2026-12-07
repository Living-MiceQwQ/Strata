package com.strata.mixin;

import com.dwinovo.numen.script.ScriptEngine;
import com.dwinovo.numen.script.lua.LuaEngine;
import com.strata.api.NativeLuaEntries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(value = LuaEngine.class, remap = false)
abstract class NumenLuaDefinitionsMixin {
    @Inject(method = "functions", at = @At("RETURN"), cancellable = true)
    private void strata$exposedFunctions(String module, String code,
                                         CallbackInfoReturnable<List<ScriptEngine.Defined>> callback) {
        callback.setReturnValue(callback.getReturnValue().stream()
                .filter(fn -> !NativeLuaEntries.retired(fn.name())).toList());
    }
}
