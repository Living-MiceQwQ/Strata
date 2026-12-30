package com.strata.mixin;

import com.dwinovo.numen.task.interact.InteractAtCompanionTask;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=InteractAtCompanionTask.class,remap=false)
abstract class NumenInteractionMixin {
    @Shadow private java.util.List<String> changes;
    @Inject(method="settle",at=@At("RETURN"),cancellable=true)
    private void strata$short(CallbackInfoReturnable<String> ci) {
        if (changes.isEmpty()) ci.setReturnValue(" — outcome_unknown");
    }
}
