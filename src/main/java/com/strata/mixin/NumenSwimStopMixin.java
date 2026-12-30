package com.strata.mixin;

import com.dwinovo.numen.FailureType;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.nav.Trip;
import com.dwinovo.numen.nav.Walked;
import com.dwinovo.numen.nav.Walking;
import com.dwinovo.numen.pathing.api.Outcome;
import com.dwinovo.numen.pathing.api.Travel;
import com.dwinovo.numen.pathing.search.Goals;
import com.dwinovo.numen.task.base.AbstractCompanionTask;
import com.dwinovo.numen.task.move.Destination;
import com.dwinovo.numen.task.move.MoveToCompanionTask;
import com.dwinovo.numen.task.move.MoveToTaskRecord;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.strata.navigation.DoorSupport;
import com.strata.navigation.SwimStop;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.HashSet;
import java.util.Set;

@Mixin(value = MoveToCompanionTask.class, remap = false)
abstract class NumenSwimStopMixin extends AbstractCompanionTask<MoveToTaskRecord, Walked> {
    @Shadow private Destination destination;
    @Unique private final Set<BlockPos> strata$visited = new HashSet<>();
    @Unique private SwimStop strata$stop;
    @Unique private boolean strata$resting;
    @Unique private boolean strata$needsDoor;
    @Unique private final com.strata.navigation.DiveWork.Plan strata$plan = new com.strata.navigation.DiveWork.Plan();
    @Unique private boolean strata$placing;

    NumenSwimStopMixin(NumenPlayer player, MoveToTaskRecord record) {
        super(player, record);
    }

    @WrapOperation(method = "walk",
            at = @At(
                    value = "INVOKE", target = "Lcom/dwinovo/numen/nav/Trip;tick()Lcom/dwinovo/numen/nav/Trip$Status;"))
    private Trip.Status strata$split(Trip trip, Operation<Trip.Status> original) {
        Trip.Status status = original.call(trip);
        if (r.travel != Travel.WALK)
            return status;
        if (status == Trip.Status.ARRIVED && strata$plan.site != null) {
            stopNav();
            strata$placing = true;
            return Trip.Status.RUNNING;
        }
        if (strata$stop != null)
            strata$stop.approaching(player);
        if (status == Trip.Status.ARRIVED && strata$stop != null) {
            stopNav();
            strata$resting = true;
            return Trip.Status.RUNNING;
        }
        if (status == Trip.Status.FAILED && strata$stop == null && trip.outcome() instanceof Outcome.Breathless dive) {
            var next = SwimStop.plan(player, dive, strata$visited);
            if (next != null) {
                if (!DoorSupport.hasDoor(player)) {
                    strata$needsDoor = true;
                    return status;
                }
                stopNav();
                strata$visited.add(next);
                strata$stop = new SwimStop(next);
                nav = Trip.to(player, Goals.at(next), Walking.spec(player.level()), next);
                return Trip.Status.RUNNING;
            }
        }
        return status;
    }

    @WrapOperation(method = "walk",
            at = @At(value = "INVOKE", target = "Lcom/dwinovo/numen/nav/Trip;failReason()Ljava/lang/String;"))
    private String strata$doorReason(Trip trip, Operation<String> original) {
        return strata$needsDoor ? "The verified swim needs 1 reusable door." : original.call(trip);
    }

    @Inject(method = "walk", at = @At("HEAD"), cancellable = true)
    private void strata$rest(CallbackInfoReturnable<TaskState> result) {
        boolean work = switch (r.arrival.how()) {
            case DIG, PLACE, USE -> true;
            default -> false;
        };
        if (work && !strata$resting && strata$stop == null) {
            if (strata$placing) {
                var state = strata$plan.breathe(player);
                if (state == DoorSupport.Result.FAILED) {
                    fail("Could not establish air at the work site.", FailureType.NO_PATH);
                    result.setReturnValue(TaskState.FAILED);
                } else {
                    if (state == DoorSupport.Result.DONE) {
                        strata$placing = false;
                        nav = Trip.to(player, destination.goal(), Walking.spec(player.level()), destination.toward());
                    }
                    result.setReturnValue(TaskState.RUNNING);
                }
                return;
            }
            if (strata$plan.site == null && nav != null) {
                strata$plan.inspect(player, r.arrival, nav.remaining());
                if (strata$plan.failure != null) {
                    stopNav();
                    fail(strata$plan.failure, FailureType.NO_PATH);
                    result.setReturnValue(TaskState.FAILED);
                    return;
                }
                if (strata$plan.waiting) {
                    player.controls().releaseAll();
                    result.setReturnValue(TaskState.RUNNING);
                    return;
                }
                if (strata$plan.site != null) {
                    stopNav();
                    nav = Trip.to(player, Goals.at(strata$plan.site), Walking.spec(player.level()), strata$plan.site);
                }
            }
        }
        if (!strata$resting)
            return;
        switch (strata$stop.tick(player)) {
            case FAILED -> {
                fail("Could not make or recover the planned air pocket.", FailureType.NO_PATH);
                result.setReturnValue(TaskState.FAILED);
            }
            case RUNNING -> result.setReturnValue(TaskState.RUNNING);
            case DONE -> {
                strata$stop = null;
                strata$resting = false;
                nav = Trip.to(player, destination.goal(), Walking.spec(player.level()), destination.toward());
            }
        }
    }

    @Inject(method = "cleanup", at = @At("HEAD"))
    private void strata$release(CallbackInfo callback) {
        strata$plan.cancel();
        if (strata$resting || strata$placing) {
            player.mouse().release();
            player.controls().releaseAll();
        }
    }
}
