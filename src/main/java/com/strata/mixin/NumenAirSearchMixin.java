package com.strata.mixin;

import com.dwinovo.numen.pathing.plan.Breath;
import com.dwinovo.numen.pathing.plan.Edit;
import com.dwinovo.numen.pathing.plan.Maneuver;
import com.dwinovo.numen.pathing.search.Search;
import com.dwinovo.numen.pathing.world.BodyStats;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.strata.navigation.WaterTravel;
import com.strata.navigation.WalkResources;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(targets = "com.dwinovo.numen.pathing.search.AStar", remap = false)
abstract class NumenAirSearchMixin {
    @Shadow @Final private Search search;
    @Shadow @Final private BodyStats body;
    // One AStar belongs to one search. The next priced edge consumes the wait.
    @Unique private int strata$wait;

    @ModifyVariable(method = "relax", at = @At("HEAD"), argsOnly = true, ordinal = 6)
    private int strata$spendStock(int alterations, @Local(argsOnly = true) Maneuver step) {
        if (alterations == 0 || step == null || !WalkResources.limitsStock(search.model().spec())) return alterations;
        int placed = 0;
        for (Edit edit : step.edits()) if (edit instanceof Edit.Place) placed++;
        return placed;
    }

    @WrapOperation(method = "relax", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/pathing/plan/Breath;after(Lcom/dwinovo/numen/pathing/plan/Breath$Air;ZD)Lcom/dwinovo/numen/pathing/plan/Breath$Air;"))
    private Breath.Air strata$refill(Breath breath, Breath.Air before, boolean submerged, double ticks,
                                     Operation<Breath.Air> after, @Local(argsOnly = true) Maneuver step) {
        strata$wait = 0;
        if (submerged && step != null && !breath.rested(before)
                && WaterTravel.airAtStart(search.view(), step, body.eyeHeight())) {
            strata$wait = WaterTravel.waitTicks(breath, before, true);
            if (strata$wait > 0) before = breath.after(before, false, strata$wait);
        }
        Breath.Air result = after.call(breath, before, submerged, ticks);
        if (!breath.lasts(result)) strata$wait = 0;
        return result;
    }

    @ModifyExpressionValue(method = "relax", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/pathing/search/Favoring;factor(J)D"))
    private double strata$chargeRefill(double factor, @Local(argsOnly = true, ordinal = 0) double cost) {
        int wait = strata$wait;
        strata$wait = 0;
        return factor + wait / cost;
    }
}
