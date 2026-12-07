package com.strata.mixin;

import com.dwinovo.numen.api.task.BrainChains;
import com.dwinovo.numen.api.task.Task;
import com.strata.tactics.VexClutchTask;
import com.strata.tactics.VexRetreatTask;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(value = BrainChains.class, remap = false)
abstract class BrainChainsMixin {

    @Inject(method = "build", at = @At("RETURN"), cancellable = true)
    private static void strata$useVexSurvival(CallbackInfoReturnable<List<Task>> callback) {
        callback.setReturnValue(callback.getReturnValue().stream().map(VexClutchTask::wrap).map(VexRetreatTask::wrap).toList());
    }
}
