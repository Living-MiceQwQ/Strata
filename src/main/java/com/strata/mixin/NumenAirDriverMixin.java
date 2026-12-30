package com.strata.mixin;

import com.dwinovo.numen.api.entity.Controls;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.pathing.api.Snapshots;
import com.dwinovo.numen.pathing.plan.Maneuver;
import com.dwinovo.numen.pathing.search.Route;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.strata.navigation.WaterTravel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.List;

@Mixin(targets = "com.dwinovo.numen.pathing.drive.Driver", remap = false)
abstract class NumenAirDriverMixin {
    @Shadow public abstract List<Route.Leg> remaining();
    @Shadow private void hold() {}
    @Shadow @org.spongepowered.asm.mixin.Final private com.dwinovo.numen.pathing.drive.Trip trip;

    // After collecting the asynchronous search and before the first input, including replans.
    @Inject(method = "drive", at = @At("HEAD"), cancellable = true)
    private void strata$pricePickup(CallbackInfo ci) {
        if (trip.goal() instanceof com.strata.pickup.PickupGoal goal
                && !trip.stalled() && com.strata.navigation.RouteReview.holdPickup(goal, trip)) {
            hold();
            ci.cancel();
        }
    }

    @Inject(method="fail",at=@At("HEAD"))
    private void strata$failedEdge(com.dwinovo.numen.pathing.drive.Journal.Replan why, Maneuver move,
            com.dwinovo.numen.pathing.drive.Blockage blockage,CallbackInfo ci) {
        if (move!=null && blockage!=null) com.strata.navigation.JourneyGuard.failed(move,blockage);
    }

    @WrapOperation(method = "drive", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lcom/dwinovo/numen/pathing/plan/Maneuver;submerged()Z"))
    private boolean strata$stopAtAir(Maneuver next, Operation<Boolean> submerged, @Local ServerPlayer body) {
        return submerged.call(next) && !WaterTravel.airAtStart(body.level(), next, body.getEyeHeight());
    }

    @Inject(method = "drive", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/pathing/drive/Lookahead;verify(Lcom/dwinovo/numen/pathing/drive/Rig;Lcom/dwinovo/numen/pathing/search/Goal;Lcom/dwinovo/numen/pathing/spec/RouteSpec;Lcom/dwinovo/numen/pathing/drive/Course;)Lcom/dwinovo/numen/pathing/drive/Lookahead$Verdict;"),
            cancellable = true)
    private void strata$holdForAir(CallbackInfo callback, @Local ServerPlayer player) {
        if (!(player instanceof NumenPlayer body) || body.getAirSupply() >= body.getMaxAirSupply()
                || body.isEyeInFluid(FluidTags.WATER)) return;
        var route = remaining();
        if (route.isEmpty()) return;
        Maneuver next = route.getFirst().maneuver();
        if (next.submerged() && WaterTravel.airAtStart(body.level(), next, Snapshots.stats(body).eyeHeight())) {
            hold();
            if (body.isInWater()) body.controls().press(Controls.Key.JUMP);
            callback.cancel();
        }
    }
}
