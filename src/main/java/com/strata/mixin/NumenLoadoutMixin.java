package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.combat.Loadout;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.EnderMan;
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
    private static void strata$meleeOnlyAgainstEndermen(NumenPlayer body, Entity target,
                                                      CallbackInfoReturnable<Loadout> callback) {
        if (target instanceof EnderMan && callback.getReturnValue().hasRanged()) {
            callback.setReturnValue(strata$newLoadout(callback.getReturnValue().melee(), null));
        }
    }
}
