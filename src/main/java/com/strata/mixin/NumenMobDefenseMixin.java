package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.tactics.AutomaticThreats;
import com.strata.tactics.TacticalSettings;
import com.strata.tactics.VexOrderTask;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(targets = "com.dwinovo.numen.task.chain.MobDefenseChain", remap = false)
abstract class NumenMobDefenseMixin {
    @Shadow private long dangerLastSeenTick;

    @Inject(method = "canRun", at = @At("HEAD"), cancellable = true)
    private void strata$vexOwnsDefense(NumenPlayer body, CallbackInfoReturnable<Boolean> callback) {
        if (body.isCreative() || body.isSpectator() || TacticalSettings.enabled()) {
            callback.setReturnValue(false);
        }
    }

    @Redirect(method = "dangersNear", at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/entity/Mob;getTarget()Lnet/minecraft/world/entity/LivingEntity;"))
    private LivingEntity strata$currentTarget(Mob mob) {
        return AutomaticThreats.targetOf(mob);
    }

    @Redirect(method = "dangersNear", at = @At(value = "INVOKE", remap = true,
            target = "Lcom/dwinovo/numen/combat/Menace;tooClose(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/LivingEntity;)Z"))
    private boolean strata$threatDistance(Entity mob, LivingEntity body) {
        return AutomaticThreats.isCandidate((NumenPlayer) body, (Mob) mob);
    }

    @Inject(method = "dangersNear", at = @At("RETURN"), cancellable = true)
    private void strata$ignoreObstructedThreats(NumenPlayer body, CallbackInfoReturnable<List<Mob>> callback) {
        List<Mob> threats = callback.getReturnValue();
        if (!threats.isEmpty()) {
            List<Mob> reachable = AutomaticThreats.reachable(body, threats).stream()
                    .filter(mob -> !VexOrderTask.attacking(body, mob.getUUID())).toList();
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
