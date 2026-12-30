package com.strata.mixin;

import com.dwinovo.numen.api.entity.Mouse;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.body.BodySchedule;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Mouse.class, remap = false)
abstract class NumenRetreatItemUseMixin {
    @Shadow @Final private ServerPlayer body;

    @Inject(method = "stopUse", at = @At("HEAD"), cancellable = true)
    private void strata$preserveUse(CallbackInfo callback) {
        if (body instanceof NumenPlayer companion && (BodySchedule.of(companion).preservesMeal(companion)
                || com.strata.tactics.ShellShot.of(companion).interceptRelease())) {
            callback.cancel();
        }
    }
}
