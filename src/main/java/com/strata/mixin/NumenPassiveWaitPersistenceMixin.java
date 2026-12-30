package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "com.dwinovo.numen.api.task.TaskPersistence", remap = false)
abstract class NumenPassiveWaitPersistenceMixin {
    @Inject(method = "remember", at = @At("HEAD"), cancellable = true)
    private static void strata$doNotReplaceTheBodyTask(NumenPlayer body, String tool, String replay,
                                                     CallbackInfo callback) {
        if ("numen.time.wait".equals(tool) || com.strata.agent.PassiveWaits.PORTAL.equals(tool)) {
            callback.cancel();
        }
    }
}
