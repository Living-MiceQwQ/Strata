package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.CompanionTickDispatcher;
import com.dwinovo.numen.api.task.Task;
import com.strata.agent.ModelBody;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "com.dwinovo.numen.api.task.CompanionBrain", remap = false)
abstract class NumenTaskActivityMixin {
    @Shadow @Final private Task currentProxy;
    @Shadow private Task holder;

    @Inject(method = "syncCurrentTask", at = @At("HEAD"))
    private void strata$publishPausedState(NumenPlayer body, CallbackInfo callback) {
        ModelBody.taskOwner(body, CompanionTickDispatcher.currentTaskFor(body.getUUID()), holder, currentProxy);
    }
}
