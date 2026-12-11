package com.strata.mixin;

import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.api.task.CompanionTickDispatcher;
import com.dwinovo.numen.api.task.TaskApi;
import com.dwinovo.numen.api.task.TaskRecord;
import com.strata.agent.PassiveWaits;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.Optional;

@Mixin(value = TaskApi.class, remap = false)
abstract class NumenPassiveWaitTasksMixin {
    @Inject(method = "stop", at = @At("HEAD"), cancellable = true)
    private static void strata$stopWait(ServerCall call, TaskApi.Stop args,
                                        CallbackInfoReturnable<TaskApi.Stopped> callback) {
        String id = args.taskId().map(String::strip).filter(s -> !s.isEmpty()).orElse(null);
        var body = call.her();
        if (id == null && CompanionTickDispatcher.currentTaskFor(body.getUUID()) != null) {
            return;
        }
        var waits = PassiveWaits.of(body).records();
        for (var wait : waits.reversed()) {
            if (!wait.getState().isTerminal() && (id == null || id.equals(wait.publicId()))) {
                wait.stop(TaskRecord.StopCause.TASK_STOP);
                callback.setReturnValue(new TaskApi.Stopped(Optional.of(wait.publicId()), Optional.empty()));
                return;
            }
        }
    }

    @Inject(method = "status", at = @At("RETURN"), cancellable = true)
    private static void strata$listWaits(ServerCall call, CallbackInfoReturnable<TaskApi.Status> callback) {
        var body = call.her();
        var waits = PassiveWaits.of(body).records();
        if (waits.isEmpty()) {
            return;
        }
        var previous = callback.getReturnValue();
        var timers = new ArrayList<>(previous.timers());
        long now = body.level().getGameTime();
        for (var wait : waits) {
            if (!wait.getState().isTerminal()) {
                timers.add(new TaskApi.Timer(wait.publicId(), (int) ((Math.max(0, wait.until - now) + 19) / 20),
                        wait.describe()));
            }
        }
        callback.setReturnValue(new TaskApi.Status(previous.taskId(), previous.task(), previous.state(),
                previous.elapsedS(), previous.budgetLeftS(), timers));
    }
}
