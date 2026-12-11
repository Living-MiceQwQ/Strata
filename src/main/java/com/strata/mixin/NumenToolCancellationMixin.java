package com.strata.mixin;

import com.strata.agent.ModelContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(targets = "com.dwinovo.numen.api.agent.tool.CompanionToolPort", remap = false)
abstract class NumenToolCancellationMixin {
    @ModifyArg(method = "cancel", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/api/agent/loop/SerialCalls;cancel(Z)Ljava/util/List;"))
    private boolean strata$reportBodyEnded(boolean stopBody) {
        return stopBody || ModelContext.bodyEnded();
    }
}
