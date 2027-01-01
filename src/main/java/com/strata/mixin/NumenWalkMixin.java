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
import com.strata.navigation.SurfaceCrossing;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import com.strata.navigation.WalkLimits;

@Mixin(value = MoveToCompanionTask.class, remap = false)
abstract class NumenWalkMixin extends AbstractCompanionTask<MoveToTaskRecord, Walked> {
    @Shadow private Destination destination;
    @Shadow private void renewLease() {}

    @Unique private com.strata.navigation.TravelPlanner strata$flight;
    @Unique private final WalkLimits strata$band = WalkLimits.current();

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method="onStart",at=@At(value="INVOKE",
            target="Lcom/dwinovo/numen/nav/Walking;spec(Lnet/minecraft/server/level/ServerLevel;)Lcom/dwinovo/numen/pathing/spec/RouteSpec;",remap=true))
    private RouteSpec strata$restrict(RouteSpec base) {
        if (r.travel!=Travel.WALK) return base;
        if (com.strata.api.CraftingStationApi.OPEN.equals(r.getToolName())) return base.edit().changes(false).build();
        if ("numen.build.place".equals(r.getToolName())) base=base.edit().alterBudget(Math.min(base.alterBudget(),4)).build();
        return WalkLimits.restrict(base,player,strata$band);
    }

    @Unique private BlockPos strata$landing;
    @Unique private Integer strata$stageY;
    @Unique private int strata$legs;
    @Unique private long strata$legStarted;

    @Unique private void strata$stage() {
        if (nav==null || r.travel!=Travel.WALK || strata$legs>=8 || !"strata.move.travel".equals(r.getToolName())
                || r.arrival.how()==Arrival.How.AWAY || destination==null) return;
        if (r.arrival.to() instanceof Where.Cell) {
            if (r.arrival.range()>8) return;
            strata$landing=WalkLimits.landing(player,destination.toward(),strata$band);
            if (strata$landing==null) return;
            strata$legs++;
            strata$legStarted=player.level().getGameTime();
            nav.retarget(com.dwinovo.numen.pathing.search.Goals.at(strata$landing),strata$landing);
        } else if (r.arrival.to() instanceof Where.Height height && !player.isInWater() && !player.isPassenger()) {
            Integer nextY = WalkLimits.nextHeightStage(player.getBlockY(), height.y(), strata$band);
            if (nextY == null) return;
            var feet = com.dwinovo.numen.nav.Feet.cell(player);
            if (feet == null) return;
            Destination staged = Destination.of(player, Arrival.to(new Where.Height(nextY), null), feet);
            strata$stageY = nextY;
            strata$legs++;
            strata$legStarted = player.level().getGameTime();
            nav.retarget(staged.goal(), staged.toward());
        }
    }

    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method="walk",at=@At(value="INVOKE",
            target="Lcom/dwinovo/numen/nav/Trip;tick()Lcom/dwinovo/numen/nav/Trip$Status;"))
    private Trip.Status strata$advance(Trip trip,com.llamalad7.mixinextras.injector.wrapoperation.Operation<Trip.Status> op) {
        if (strata$landing!=null && (strata$landing.distToCenterSqr(player.position())<6.25
                || player.level().getGameTime()-strata$legStarted>400)) {
            boolean progressed=strata$landing.distToCenterSqr(player.position())<6.25;
            strata$landing=null;
            trip.retarget(destination.goal(),destination.toward());
            if (progressed) strata$stage();
        } else if (strata$stageY != null && (Math.abs(player.getBlockY() - strata$stageY) <= 2
                || player.level().getGameTime() - strata$legStarted > 600)) {
            boolean progressed = Math.abs(player.getBlockY() - strata$stageY) <= 2;
            strata$stageY = null;
            trip.retarget(destination.goal(), destination.toward());
            if (progressed) strata$stage();
        }
        var status=op.call(trip);
        if (strata$stageY != null && status != Trip.Status.RUNNING) {
            boolean arrived = status == Trip.Status.ARRIVED && Math.abs(player.getBlockY() - strata$stageY) <= 2;
            strata$stageY = null;
            if (!arrived && trip.failType() != FailureType.NO_PATH) return status;
            stopNav();
            nav = Trip.to(player, destination.goal(), strata$restrict(Walking.spec(player.level())), destination.toward());
            if (arrived) strata$stage();
            return Trip.Status.RUNNING;
        }
        if (strata$landing==null || status==Trip.Status.RUNNING) return status;
        boolean arrived=status==Trip.Status.ARRIVED && strata$landing.distToCenterSqr(player.position())<6.25;
        strata$landing=null;
        if (!arrived && trip.failType()!=FailureType.NO_PATH) return status;
        stopNav();
        nav=Trip.to(player,destination.goal(),strata$restrict(Walking.spec(player.level())),destination.toward());
        if (arrived) strata$stage();
        return Trip.Status.RUNNING;
    }

    @Unique private SurfaceCrossing strata$crossing;
    @Unique private long strata$nextShoreCheck;
    @Unique private PortalTravel strata$portal;
    @Unique private Pending<SeaPlanner.Result> strata$seaPlan;
    @Unique private SeaPassage strata$seaPassage;
    @Unique private SeaPlanner.Route strata$seaRoute;
    @Unique private long strata$nextSeaCheck;
    @Unique private boolean strata$seaResumed;

    NumenWalkMixin(NumenPlayer player, MoveToTaskRecord record) {
        super(player, record);
    }

    @Unique private net.minecraft.world.entity.Entity strata$original;

    @Inject(method = "preparation", at = @At("RETURN"),cancellable=true)
    private void strata$bindEntity(CallbackInfoReturnable<com.dwinovo.numen.api.task.Preparation> result) {
        if (destination != null) {
            strata$captureEntity();
            if (strata$band != null && !strata$band.contains(destination.toward().getY())) {
                var data = java.util.Map.<String, Object>of(
                        "reason", "outside_y_range",
                        "target_y", destination.toward().getY(),
                        "min_y", strata$band.min(),
                        "max_y", strata$band.max());
                result.setReturnValue(com.dwinovo.numen.api.task.Preparation.refused(com.dwinovo.numen.api.task.TaskResult.fail(
                        com.dwinovo.numen.script.ErrorKind.BAD_ARGUMENT,
                        "outside_y_range: destination y=" + destination.toward().getY()
                                + " outside [" + strata$band.min() + ", " + strata$band.max() + "]",
                        null, data)));
            }
        }
    }

    @Inject(method = "onStart", at = @At("RETURN"))
    private void strata$bindOnStart(CallbackInfo callback) {
        if (destination != null) strata$captureEntity();
        if (nav!=null && destination!=null && strata$band==null)
            strata$flight=com.strata.navigation.TravelPlanner.begin(player,r,destination);
        if (strata$flight==null) strata$stage();
    }

    @Unique
    private void strata$captureEntity() {
        if (strata$original == null && r.arrival.to() instanceof Where.Mob mob)
            strata$original = mob.ref().in(player.level());
    }

    @Inject(method = "onTick", at = @At("HEAD"), cancellable = true)
    private void strata$checkDestination(CallbackInfoReturnable<TaskState> result) {
        if (strata$band != null && !strata$band.contains(player.getBlockY())) {
            stopNav();
            WalkLimits.recordExit(player.getUUID(), player.getBlockY(), strata$band.min(), strata$band.max());
            fail("left_y_range: feet at y=" + player.getBlockY()
                    + " left allowed band [" + strata$band.min() + ", " + strata$band.max() + "]", FailureType.NO_PATH);
            result.setReturnValue(TaskState.FAILED);
            return;
        }
        if (player.isSleeping()) {
            stopNav();
            player.controls().releaseAll();
            fail("sleeping: wait for wake or use numen.use.wake() before moving", FailureType.NO_PATH);
            result.setReturnValue(TaskState.FAILED);
            return;
        }
        if (strata$flight!=null) {
            if (strata$flight.pending()) {
                var air=strata$flight.poll(player);
                if (strata$flight.pending()) {
                    result.setReturnValue(TaskState.RUNNING);
                    return;
                }
                if (air!=null) {
                    stopNav();
                    nav=air;
                } else {
                    strata$flight=null;
                    strata$stage();
                }
            }
            if (strata$flight!=null && strata$flight.flying()) {
                var status=strata$flight.continueFlight(player) ? nav.tick() : Trip.Status.FAILED;
                if (status==Trip.Status.RUNNING) {
                    if (nav.progressing()) renewLease();
                } else {
                    stopNav();
                    strata$flight.cancel(player);
                    strata$flight=status==Trip.Status.ARRIVED
                            ? com.strata.navigation.TravelPlanner.begin(player,r,destination) : null;
                    nav=Trip.to(player,destination.goal(),Walking.spec(player.level()),destination.toward());
                    if (strata$flight==null) strata$stage();
                }
                result.setReturnValue(TaskState.RUNNING);
                return;
            }
        }
        if (strata$crossing == null && nav != null && strata$band == null && strata$landing == null
                && strata$portal == null && strata$seaPlan == null && strata$seaPassage == null
                && r.travel == Travel.WALK && r.sailing && "strata.move.travel".equals(r.getToolName())
                && r.arrival.to() instanceof Where.Cell cell && r.arrival.how() != Arrival.How.AWAY
                && r.arrival.range() <= 4 && player.level().getGameTime() >= strata$nextShoreCheck) {
            strata$nextShoreCheck = player.level().getGameTime() + 4;
            strata$crossing = SurfaceCrossing.begin(player,r,cell.pos());
            if (strata$crossing != null) {
                strata$nextShoreCheck = Long.MAX_VALUE;
                stopNav();
                player.controls().releaseAll();
            }
        }
        if (strata$crossing != null) {
            var status = strata$crossing.tick(player);
            if (status == com.dwinovo.numen.nav.BoatNav.Status.RUNNING) {
                if (strata$crossing.progressing()) renewLease();
                result.setReturnValue(TaskState.RUNNING);
                return;
            }
            strata$crossing.stop();
            strata$crossing = null;
            if (player.isPassenger()) {
                fail("Still aboard. Check the landing before dismounting.",FailureType.BOXED_IN);
                result.setReturnValue(TaskState.FAILED);
                return;
            }
            nav = Trip.to(player,destination.goal(),strata$restrict(Walking.spec(player.level())),destination.toward());
        }
        // Item walks have separate pickup receipts, including success on removal.
        if (!(strata$original instanceof net.minecraft.world.entity.LivingEntity original)) return;
        if (original.isAlive() && original.level() == player.level()
                && com.strata.tactics.EndermanWatch.of(player).deferred(player, original)) {
            stopNav();
            fail("pursuit_deferred: let self-defense handle its return.", FailureType.NO_PATH);
            result.setReturnValue(TaskState.FAILED);
            return;
        }
        if (!original.isAlive() || original.level() != player.level()
                || player.level().getEntity(original.getUUID()) != original) {
            stopNav();
            player.controls().releaseAll();
            fail("Walk target died, left, respawned or changed dimension.", FailureType.TARGET_LOST);
            result.setReturnValue(TaskState.FAILED);
        }
    }

    @Inject(method = "walk", at = @At("HEAD"), cancellable = true)
    private void strata$destination(CallbackInfoReturnable<TaskState> result) {
        if (strata$landing!=null || r.travel != Travel.WALK || r.arrival.how() != Arrival.How.AT
                || !(r.arrival.to() instanceof Where.Cell cell)) return;
        if (strata$portal == null && player.level().hasChunkAt(cell.pos())) {
            var block = player.level().getBlockState(cell.pos()).getBlock();
            RouteSpec normal = WalkLimits.restrict(Walking.spec(player.level()),player,strata$band);
            RouteSpec allowed = PortalTravel.allow(normal, block);
            if (allowed != normal) {
                stopNav();
                strata$portal = new PortalTravel(player, cell.pos());
                nav = Trip.to(player, strata$portal.approach(destination.goal()), allowed, cell.pos());
            }
        }
        if (strata$portal == null) {
            if (strata$band==null) strata$seaEntrance(cell.pos(), result);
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
        if (strata$flight!=null) strata$flight.cancel(player);
        if (strata$crossing != null) strata$crossing.stop();
        if (strata$seaPlan != null) strata$seaPlan.cancel();
        if (strata$seaPassage != null) strata$seaPassage.stop(player);
        if (strata$portal != null) player.controls().releaseAll();
    }
}
