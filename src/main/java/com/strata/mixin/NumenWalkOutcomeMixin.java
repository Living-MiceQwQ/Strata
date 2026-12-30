package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskResult;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.script.ErrorKind;
import com.dwinovo.numen.task.base.AbstractCompanionTask;
import com.strata.navigation.WalkLimits;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = AbstractCompanionTask.class, remap = false)
abstract class NumenWalkOutcomeMixin {
    @Shadow @Final protected NumenPlayer player;

    @Inject(method = "outcome", at = @At("RETURN"), cancellable = true)
    private void strata$attachBandExitData(TaskState state, String progress, CallbackInfoReturnable<TaskResult> ci) {
        if (player == null) return;
        TaskResult result = ci.getReturnValue();
        if (result == null || result.success() || result.message() == null
                || !result.message().startsWith("left_y_range:")) {
            return;
        }
        WalkLimits.BandExit exit = WalkLimits.consumeExit(player.getUUID());
        if (exit != null) {
            ci.setReturnValue(TaskResult.fail(
                    result.kind() != null ? result.kind() : ErrorKind.NO_PATH,
                    result.message(),
                    result.hint(),
                    exit.toMap()));
        }
    }
}
