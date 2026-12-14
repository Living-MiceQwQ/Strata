package com.strata.mixin;

import com.dwinovo.numen.FailureType;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.nav.Trip;
import com.dwinovo.numen.nav.Walked;
import com.dwinovo.numen.nav.Walking;
import com.dwinovo.numen.pathing.api.Travel;
import com.dwinovo.numen.pathing.search.Pending;
import com.dwinovo.numen.pathing.spec.RouteSpec;
import com.dwinovo.numen.task.base.AbstractCompanionTask;
import com.dwinovo.numen.task.move.Arrival;
import com.dwinovo.numen.task.move.Destination;
import com.dwinovo.numen.task.move.MoveToCompanionTask;
import com.dwinovo.numen.task.move.MoveToTaskRecord;
import com.dwinovo.numen.task.move.Where;
import com.strata.navigation.PortalTravel;
import com.strata.navigation.SeaPassage;
import com.strata.navigation.SeaPlanner;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;

@Mixin(value = MoveToCompanionTask.class, remap = false)
abstract class NumenWalkMixin extends AbstractCompanionTask<MoveToTaskRecord, Walked> {
    @Shadow private Destination destination;
    @Shadow private void renewLease() {}

    @Unique private PortalTravel strata$portal;
    @Unique private Pending<SeaPlanner.Result> strata$seaPlan;
    @Unique private SeaPassage strata$seaPassage;
    @Unique private SeaPlanner.Route strata$seaRoute;
    @Unique private long strata$nextSeaCheck;
    @Unique private boolean strata$seaResumed;

    NumenWalkMixin(NumenPlayer player, MoveToTaskRecord record) {
        super(player, record);
    }

    @Inject(method = "walk", at = @At("HEAD"), cancellable = true)
    private void strata$destination(CallbackInfoReturnable<TaskState> result) {
        if (r.travel != Travel.WALK || r.arrival.how() != Arrival.How.AT
                || !(r.arrival.to() instanceof Where.Cell cell)) return;
        if (strata$portal == null && player.level().hasChunkAt(cell.pos())) {
            var block = player.level().getBlockState(cell.pos()).getBlock();
            RouteSpec normal = Walking.spec(player.level());
            RouteSpec allowed = PortalTravel.allow(normal, block);
            if (allowed != normal) {
                stopNav();
                strata$portal = new PortalTravel(player, cell.pos());
                nav = Trip.to(player, strata$portal.approach(destination.goal()), allowed, cell.pos());
            }
        }
        if (strata$portal == null) {
            strata$seaEntrance(cell.pos(), result);
            return;
        }
        if (strata$portal.crossed(player)) {
            stopNav();
            player.controls().releaseAll();
            result.setReturnValue(TaskState.SUCCESS);
        } else if (strata$portal.onRim(player)) {
            stopNav();
            if (strata$portal.enter(player)) {
                result.setReturnValue(TaskState.RUNNING);
            } else {
                fail("The portal did not transport me.", FailureType.NO_PATH);
                result.setReturnValue(TaskState.FAILED);
            }
        }
    }

    @Unique
    private void strata$seaEntrance(BlockPos target, CallbackInfoReturnable<TaskState> result) {
        if (strata$seaResumed) return;
        if (strata$seaPassage == null) {
            if (strata$seaPlan == null) {
                long now = player.level().getGameTime();
                if (now < strata$nextSeaCheck) return;
                strata$nextSeaCheck = now + 20;
                if (!SeaPlanner.candidate(player, target)) return;
                stopNav();
                strata$seaPlan = SeaPlanner.submit(player, target, destination.goal());
            }
            var plan = strata$seaPlan.poll();
            if (plan == null) {
                result.setReturnValue(TaskState.RUNNING);
                return;
            }
            strata$seaPlan = null;
            if (plan.status() == SeaPlanner.Status.ORDINARY) {
                strata$seaResumed = true;
                nav = Trip.to(player, destination.goal(), plan.ordinary(), destination.toward());
                return;
            }
            if (plan.status() != SeaPlanner.Status.READY) {
                switch (plan.status()) {
                    case MISSING -> fail("The verified route needs " + plan.missing() + ".", FailureType.NO_MATERIAL);
                    case INCOMPLETE -> fail("search_incomplete: the search hit a limit or unknown terrain. "
                            + "Try a closer waypoint before continuing.", FailureType.UNKNOWN);
                    case UNREACHABLE -> fail("No safe seafloor route reaches this destination. "
                            + "Choose a different target.", FailureType.NO_PATH);
                    default -> throw new IllegalStateException("Unexpected route status " + plan.status());
                }
                result.setReturnValue(TaskState.FAILED);
                return;
            }
            strata$seaRoute = plan.route();
            strata$seaPassage = new SeaPassage(player, strata$seaRoute, this::recordBreak);
        }
        renewLease();
        switch (strata$seaPassage.tick(player)) {
            case RUNNING -> result.setReturnValue(TaskState.RUNNING);
            case FAILED -> {
                fail("Seafloor entrance: " + strata$seaPassage.reason() + ".", strata$seaPassage.failure());
                result.setReturnValue(TaskState.FAILED);
            }
            case DONE -> {
                strata$seaResumed = true;
                nav = Trip.to(player, destination.goal(), strata$seaRoute.walking(), destination.toward());
            }
        }
    }

    @Inject(method = "value()Lcom/dwinovo/numen/nav/Walked;", at = @At("RETURN"), cancellable = true)
    private void strata$seaReceipt(CallbackInfoReturnable<Walked> result) {
        if (strata$seaPassage == null) return;
        var added = strata$seaPassage.placed();
        if (added.isEmpty()) return;
        Walked ordinary = result.getReturnValue();
        var placements = new ArrayList<>(added);
        placements.addAll(ordinary.placedAt());
        result.setReturnValue(new Walked(ordinary.pos(), ordinary.distanceLeft(), ordinary.dug(),
                ordinary.placed() + added.size(), ordinary.dugAt(), placements, ordinary.rulings(), ordinary.flown(),
                ordinary.tookOffAt(), ordinary.landedAt(), ordinary.flying(), ordinary.glided()));
    }

    @Inject(method = "cleanup", at = @At("HEAD"))
    private void strata$clearMovement(CallbackInfo callback) {
        if (strata$seaPlan != null) strata$seaPlan.cancel();
        if (strata$seaPassage != null) strata$seaPassage.stop(player);
        if (strata$portal != null) player.controls().releaseAll();
    }
}
