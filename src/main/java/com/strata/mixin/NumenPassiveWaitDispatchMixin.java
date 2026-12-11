package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskRecord;
import com.dwinovo.numen.api.task.TaskResult;
import com.dwinovo.numen.task.wait.WaitTaskRecord;
import com.strata.agent.PassiveWaits;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Consumer;

@Mixin(targets = "com.dwinovo.numen.api.task.TaskDispatch", remap = false)
abstract class NumenPassiveWaitDispatchMixin {
    @Inject(method = "runSync", at = @At("HEAD"), cancellable = true)
    private static void strata$waitWithoutBody(NumenPlayer body, TaskRecord<?> record, Consumer<TaskResult> reply,
                                               CallbackInfo callback) {
        if (record instanceof WaitTaskRecord wait) {
            PassiveWaits.of(body).start(body, wait, reply);
            callback.cancel();
        }
    }
}
