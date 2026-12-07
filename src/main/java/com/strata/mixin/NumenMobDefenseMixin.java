package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.tactics.AutomaticThreats;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(targets = "com.dwinovo.numen.task.chain.MobDefenseChain", remap = false)
abstract class NumenMobDefenseMixin {
    @Shadow private long dangerLastSeenTick;

    @Inject(method = "dangersNear", at = @At("RETURN"), cancellable = true)
    private void strata$ignoreObstructedThreats(NumenPlayer body, CallbackInfoReturnable<List<Mob>> callback) {
        List<Mob> threats = callback.getReturnValue();
        if (!threats.isEmpty()) {
            List<Mob> reachable = AutomaticThreats.reachable(body, threats);
            if (reachable.isEmpty()) {
                dangerLastSeenTick = Long.MIN_VALUE;
            }
            callback.setReturnValue(reachable);
        }
    }

    @Inject(method = "describe", at = @At("RETURN"), cancellable = true)
    private void strata$describeFallbackDefense(CallbackInfoReturnable<String> callback) {
        callback.setReturnValue("自动应对身边的危险。");
    }
}
