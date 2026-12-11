package com.strata.mixin;

import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.strata.agent.ModelContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.List;

@Mixin(targets = "com.dwinovo.numen.api.agent.request.AgentRequestContext", remap = false)
abstract class NumenAgentContextMixin {
    @ModifyVariable(method = "turn", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static List<ConvoState.Msg> strata$outgoingHistory(List<ConvoState.Msg> history) {
        return ModelContext.project(history);
    }
}
