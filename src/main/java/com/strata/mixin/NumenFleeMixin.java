package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.strata.tactics.AutomaticThreats;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(targets = "com.dwinovo.numen.task.chain.FleeChain", remap = false)
abstract class NumenFleeMixin {
    @Inject(method = "chasers", at = @At("RETURN"), cancellable = true)
    private static void strata$ignoreObstructedChasers(NumenPlayer body, CallbackInfoReturnable<List<Mob>> callback) {
        callback.setReturnValue(AutomaticThreats.reachable(body, callback.getReturnValue()));
    }

    @ModifyExpressionValue(method = "canRun", at = @At(value = "INVOKE", remap = true,
            target = "Lcom/dwinovo/numen/combat/Menace;hostilesAround(Lnet/minecraft/world/entity/Entity;D)Ljava/util/List;"))
    private List<Mob> strata$ignoreObstructedThreats(List<Mob> threats, NumenPlayer body) {
        return AutomaticThreats.reachable(body, threats);
    }
}
