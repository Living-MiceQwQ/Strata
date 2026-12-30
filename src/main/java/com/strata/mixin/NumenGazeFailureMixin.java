package com.strata.mixin;

import com.dwinovo.numen.FailureType;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.task.base.AbstractCompanionTask;
import com.strata.tactics.GazeGuard;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = AbstractCompanionTask.class, remap = false)
abstract class NumenGazeFailureMixin {
    @Shadow protected abstract void fail(String why, FailureType type);
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void strata$blocked(NumenPlayer body, CallbackInfoReturnable<TaskState> result) {
        if (body.isCreative() || body.isSpectator()) return;
        if (GazeGuard.of(body).sidestep(body)) {
            result.setReturnValue(TaskState.RUNNING);
        } else if (GazeGuard.of(body).stuck(body)) {
            fail("Cannot aim safely without staring at a neutral enderman. Change position.", FailureType.NO_PATH);
            result.setReturnValue(TaskState.FAILED);
        }
    }
}
