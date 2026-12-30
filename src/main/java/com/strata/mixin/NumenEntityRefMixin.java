package com.strata.mixin;

import com.dwinovo.numen.api.sdk.EntityLabel;
import com.dwinovo.numen.api.sdk.EntityRef;
import com.strata.api.TargetLookup;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = EntityRef.class, remap = false)
abstract class NumenEntityRefMixin {
    @Shadow @Final private String label;

    @Inject(method = "in", at = @At("HEAD"), cancellable = true)
    private void strata$resolveFlexibleTarget(ServerLevel level, CallbackInfoReturnable<Entity> ci) {
        if (label != null && !EntityLabel.valid(label)) {
            ci.setReturnValue(TargetLookup.resolveEntity(level, label));
        }
    }
}
