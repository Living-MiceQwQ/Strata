package com.strata.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;
import com.dwinovo.numen.api.sdk.ApiFunction;
import com.dwinovo.numen.api.task.TaskResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = NumenEvents.class, remap = false)
abstract class NumenWaitEventsMixin {
    @ModifyExpressionValue(method = "taskFinished", at = @At(value = "INVOKE", target = "Ljava/lang/String;equals(Ljava/lang/Object;)Z"))
    private static boolean strata$queueWaitResult(boolean stopped, NumenPlayer body, String id, String tool,
                                                  String status, TaskResult result, ApiFunction function) {
        return stopped || "numen.time.wait".equals(tool) || com.strata.agent.PassiveWaits.PORTAL.equals(tool);
    }
}
