package com.strata.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(targets = "com.dwinovo.numen.api.task.TimerRegistry", remap = false)
abstract class NumenTimerPriorityMixin {
    @ModifyArg(method = "fireDue", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/api/event/NumenEvents;emit(Lcom/dwinovo/numen/api/entity/NumenPlayer;Ljava/lang/String;Ljava/util/Map;Ljava/lang/String;Z)V"), index = 4)
    private boolean strata$queueTimer(boolean urgent) {
        return false;
    }
}
