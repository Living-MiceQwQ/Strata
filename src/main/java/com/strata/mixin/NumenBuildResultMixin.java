package com.strata.mixin;

import com.dwinovo.numen.task.build.BuildCompanionTask;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = BuildCompanionTask.class, remap = false)
abstract class NumenBuildResultMixin {
    @Shadow protected abstract BuildCompanionTask.Placed value();

    @Inject(method="successMessage", at=@At("RETURN"), cancellable=true)
    private void strata$report(CallbackInfoReturnable<String> result) {
        var placed = value();
        if (placed.completed() < placed.requested()) {
            result.setReturnValue((placed.completed() == 0 ? "No cells completed. " : "Partially completed. ")
                    + result.getReturnValue() + " effect=" + com.strata.agent.ActionEffects.completion(
                            placed.completed(), placed.requested()) + " completed=" + placed.completed()
                    + "/" + placed.requested() + ". Check unplaced before any further operation.");
        }
    }
}
