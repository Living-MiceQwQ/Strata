package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskSelector;
import com.strata.tactics.TacticalSettings;
import com.strata.tactics.VexIdleTask;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(value = TaskSelector.class, remap = false)
abstract class VexIdleSelectionMixin {

    @Inject(method = "select", at = @At("RETURN"), cancellable = true)
    private static void strata$vexIdle(List<Task> reflexes, Task sync, Task current, List<Task> idle,
                                       NumenPlayer body, CallbackInfoReturnable<Task> callback) {
        if (callback.getReturnValue() != null || sync != null || current != null || !TacticalSettings.enabled()) {
            return;
        }
        VexIdleTask standby = VexIdleTask.forBody(body);
        if (standby.canRun(body)) {
            callback.setReturnValue(standby);
        }
    }
}
