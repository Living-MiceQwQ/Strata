package com.strata.mixin;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.strata.tactics.CrossbowTiming;

@Mixin(net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal.class)
abstract class CrossbowGoalMixin {
    @Shadow private int attackDelay;
    @Shadow @org.spongepowered.asm.mixin.Final private net.minecraft.world.entity.monster.Monster mob;
    @Inject(method = "tick", at = @At("TAIL"))
    private void strata$observe(CallbackInfo ci) {
        CrossbowTiming.observe(mob, attackDelay);
    }
}
