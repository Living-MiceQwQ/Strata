package com.strata.mixin;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.strata.tactics.CrossbowTiming;

@Mixin(net.minecraft.world.entity.ai.behavior.CrossbowAttack.class)
abstract class CrossbowBehaviorMixin {
    @Shadow private int attackDelay;

    @Inject(method = "tick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Mob;J)V",
            at = @At("TAIL"))
    private void strata$observe(net.minecraft.server.level.ServerLevel level, net.minecraft.world.entity.Mob mob, long now,
            CallbackInfo ci) {
        CrossbowTiming.observe(mob, attackDelay);
    }
}
