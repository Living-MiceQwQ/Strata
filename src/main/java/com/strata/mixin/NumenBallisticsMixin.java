package com.strata.mixin;

import com.dwinovo.numen.act.Ballistics;
import com.dwinovo.numen.api.combat.Aim;
import com.dwinovo.numen.api.combat.Flight;
import com.strata.tactics.ArrowSolver;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Ballistics.class, remap = false)
abstract class NumenBallisticsMixin {
    @Inject(method = "findArrowShot", at = @At("HEAD"), cancellable = true, require = 1)
    private static void strata$solve(Level level, Entity shooter, Entity target, double speed, double gravity,
            double drag, double radius, double range, boolean copies, CallbackInfoReturnable<Aim> result) {
        result.setReturnValue(ArrowSolver.find(level, shooter, target,
                new Flight.Arc(speed, gravity, drag, radius, copies), range));
    }
}
