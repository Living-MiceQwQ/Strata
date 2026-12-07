package com.strata.mixin;

import com.strata.api.NativeLuaEntries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(targets = "com.dwinovo.numen.api.task.TaskPersistence", remap = false)
abstract class NumenSavedTaskMixin {
    @ModifyArg(method = "replay", at = @At(value = "INVOKE", target = "Lcom/dwinovo/numen/api/program/ServerPrograms;"
            + "launch(Lcom/dwinovo/numen/api/entity/NumenPlayer;Ljava/lang/String;Ljava/lang/String;"
            + "Lcom/dwinovo/numen/api/program/CallObserver;Ljava/util/function/Consumer;)V"), index = 2)
    private static String strata$resumeCanonicalCall(String program) {
        return NativeLuaEntries.resumeCall(program);
    }
}
