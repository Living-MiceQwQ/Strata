package com.strata.mixin;

import com.dwinovo.numen.api.combat.Aim;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.tactics.RangedTactics;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Allows full 20-tick bow draw on long-range shots (> 28 blocks) so ballistic arcs reach full range. */
@Mixin(targets = "com.dwinovo.numen.task.combat.RangedShot", remap = false)
abstract class NumenRangedShotMixin {
    @Shadow @Final private NumenPlayer player;
    @Shadow @Final private boolean crossbow;
    @org.spongepowered.asm.mixin.Unique
    private double strata$targetDistance;

    @Inject(method = "tickUsing", at = @At("HEAD"))
    private void strata$captureDistance(Aim aim, Entity target, CallbackInfo ci) {
        strata$targetDistance = (!crossbow && target != null) ? player.distanceTo(target) : 0.0;
    }

    @ModifyConstant(method = "tickUsing", constant = @Constant(intValue = 15))
    private int strata$drawTicksForDistance(int original) {
        return RangedTactics.requiredBowDrawTicks(strata$targetDistance);
    }
}
