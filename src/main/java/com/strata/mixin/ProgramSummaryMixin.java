package com.strata.mixin;

import com.dwinovo.numen.api.agent.loop.Program;
import com.dwinovo.numen.script.ScriptCall;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.strata.agent.ProgramSummary;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import java.util.List;

@Mixin(value = Program.class, remap = false)
abstract class ProgramSummaryMixin {
    @Shadow @Final private String id;
    @Shadow @Final private List<ScriptCall.Called> calls;

    @ModifyExpressionValue(method = "end(Lcom/dwinovo/numen/script/ScriptCall$End;Ljava/lang/String;)V",
            at = @At(value = "INVOKE", target = "Lcom/dwinovo/numen/script/ScriptCall$End;receipt()Ljava/lang/String;"))
    private String strata$summary(String receipt) { return com.strata.agent.ActionEffects.attach(id, ProgramSummary.add(id, receipt, calls)); }
}
