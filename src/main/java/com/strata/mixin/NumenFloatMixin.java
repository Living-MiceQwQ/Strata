package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.chain.FloatChain;
import com.dwinovo.numen.pathing.api.Snapshots;
import com.dwinovo.numen.pathing.plan.Stance;
import com.strata.body.BodySchedule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = FloatChain.class, remap = false)
abstract class NumenFloatMixin {
    @Inject(method = "assist", at = @At("HEAD"), cancellable = true)
    private void strata$letTheWalkSettle(NumenPlayer body, CallbackInfo callback) {
        if (body.isInWater() && BodySchedule.of(body).walking(body)) {
            Stance stance = Stance.at(body.level(), Snapshots.stats(body), body.blockPosition());
            if (stance != null && stance.grounded()) {
                callback.cancel();
            }
        }
    }
}
