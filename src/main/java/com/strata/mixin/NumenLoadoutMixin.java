package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.combat.Loadout;
import net.minecraft.world.entity.Entity;
import com.strata.tactics.CombatTargets;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Loadout.class, remap = false)
abstract class NumenLoadoutMixin {
    @Invoker("<init>")
    static Loadout strata$newLoadout(Loadout.Pick melee, Loadout.Ranged ranged) {
        throw new AssertionError();
    }

    @Inject(method = "forTarget", at = @At("RETURN"), cancellable = true)
    private static void strata$meleeAgainstImmuneTargets(NumenPlayer body, Entity target,
                                                      CallbackInfoReturnable<Loadout> callback) {
        if (CombatTargets.of(target) != CombatTargets.NORMAL && callback.getReturnValue().hasRanged()) {
            callback.setReturnValue(strata$newLoadout(callback.getReturnValue().melee(), null));
        }
    }
}
