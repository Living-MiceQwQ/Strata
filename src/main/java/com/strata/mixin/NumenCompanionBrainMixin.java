package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskRecord;
import com.dwinovo.numen.task.wait.WaitTaskRecord;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.strata.agent.PassiveWaits;
import com.strata.body.BodySchedule;
import com.strata.tactics.CombatEngagement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.dwinovo.numen.api.task.CompanionBrain", remap = false)
abstract class NumenCompanionBrainMixin {
    @Shadow private NumenPlayer body;

    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/api/task/TaskSelector;select(Ljava/util/List;Lcom/dwinovo/numen/api/task/Task;Lcom/dwinovo/numen/api/task/Task;Ljava/util/List;Lcom/dwinovo/numen/api/entity/NumenPlayer;)Lcom/dwinovo/numen/api/task/Task;"))
    private Task strata$rememberController(Task selected, NumenPlayer companion) {
        BodySchedule.of(companion).selected(companion, selected);
        return selected;
    }

    @Inject(method = "assign", at = @At("HEAD"), cancellable = true)
    private void strata$startBackgroundWait(NumenPlayer companion, TaskRecord<?> record, Task runner, CallbackInfo callback) {
        if (record instanceof WaitTaskRecord wait) {
            PassiveWaits.of(companion).start(companion, wait, null);
            callback.cancel();
        }
    }

    @Inject(method = "recordOf", at = @At("RETURN"), cancellable = true)
    private void strata$findWaitingCall(String id, CallbackInfoReturnable<TaskRecord<?>> callback) {
        if (callback.getReturnValue() == null && body != null) {
            callback.setReturnValue(PassiveWaits.of(body).byCall(id));
        }
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void strata$finishTick(NumenPlayer companion, CallbackInfo callback) {
        CombatEngagement.of(companion).expire();
        BodySchedule.of(companion).finishTick(companion);
        PassiveWaits.of(companion).tick(companion);
    }

    @Inject(method = "dropActiveNoResult", at = @At("HEAD"))
    private void strata$dropWaits(NumenPlayer companion, CallbackInfo callback) {
        PassiveWaits.of(companion).onDeath(companion);
    }

    @Inject(method = "finalizeActive", at = @At("HEAD"))
    private void strata$finishWaits(NumenPlayer companion, CallbackInfo callback) {
        PassiveWaits waits = PassiveWaits.of(companion);
        waits.cancel(TaskRecord.StopCause.BODY_LEFT);
        waits.tick(companion);
    }
}
