package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskState;
import com.strata.navigation.BreathRescue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.dwinovo.numen.task.chain.BreathChain", remap = false)
abstract class NumenBreathMixin {
    @Inject(method = "canRun", at = @At("RETURN"), cancellable = true)
    private void strata$budgetTimeToNavigate(NumenPlayer body, CallbackInfoReturnable<Boolean> callback) {
        callback.setReturnValue(BreathRescue.of(body).canRun(body, callback.getReturnValue()));
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void strata$followBreathingRoute(NumenPlayer body, CallbackInfoReturnable<TaskState> callback) {
        BreathRescue.of(body).tick(body);
        callback.setReturnValue(TaskState.RUNNING);
    }

    @Inject(method = "stop", at = @At("HEAD"))
    private void strata$releaseBreathingRoute(NumenPlayer body, Task.StopReason reason, CallbackInfo callback) {
        BreathRescue.of(body).stop(body, reason);
    }
}
