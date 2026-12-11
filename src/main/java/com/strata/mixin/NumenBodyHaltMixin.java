package com.strata.mixin;

import com.dwinovo.numen.api.agent.loop.AgentLoop;
import com.dwinovo.numen.api.agent.loop.HaltReason;
import com.dwinovo.numen.api.agent.loop.ToolPort;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.strata.agent.ModelContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(value = AgentLoop.class, remap = false)
abstract class NumenBodyHaltMixin {
    @WrapOperation(method = "halt(Lcom/dwinovo/numen/api/agent/loop/HaltReason;Ljava/lang/String;)V",
            at = @At(value = "INVOKE", target = "Lcom/dwinovo/numen/api/agent/loop/ToolPort;cancel(Z)Ljava/util/List;"))
    private List<String> strata$bodyHasEnded(ToolPort tools, boolean stopBody, Operation<List<String>> original,
                                             HaltReason reason) {
        if (reason == HaltReason.DEATH || reason == HaltReason.REMOVED) {
            return ModelContext.onBodyEnded(() -> original.call(tools, stopBody));
        }
        return original.call(tools, stopBody);
    }
}
