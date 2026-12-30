package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.CompanionTickDispatcher;
import com.dwinovo.numen.api.task.TaskRecord;
import com.strata.agent.PassiveWaits;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = CompanionTickDispatcher.class, remap = false)
abstract class NumenPassiveWaitStopMixin {
    @Inject(method = "cancelFor", at = @At("HEAD"))
    private static void strata$cancelWaiting(NumenPlayer body, CallbackInfo callback) {
        com.strata.api.CreativeApi.interrupt(body);
        com.strata.api.ObserveApi.clear(body);
        PassiveWaits.of(body).cancel(TaskRecord.StopCause.OWNER);
    }
}
