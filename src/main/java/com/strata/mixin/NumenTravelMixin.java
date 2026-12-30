package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.ConsentItem;
import com.dwinovo.numen.nav.Trip;
import com.dwinovo.numen.pathing.api.Navigation;
import com.dwinovo.numen.pathing.api.Travel;
import com.dwinovo.numen.pathing.search.Route;
import com.strata.body.BodySchedule;
import com.strata.survival.IdleEatingTask;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.*;
import com.strata.navigation.*;
import com.strata.StrataMod;
import com.dwinovo.numen.FailureType;
import com.dwinovo.numen.api.task.CompanionTickDispatcher;
import com.dwinovo.numen.pathing.plan.Threats;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Trip.class, remap = false)
abstract class NumenTravelMixin {
    @Shadow @Final private NumenPlayer player;
    @Shadow private Navigation navigation;
    @Shadow private List<net.minecraft.world.item.Item> materials;
    @Shadow private Travel travel;
    @Shadow private Route seed;
    @Shadow private Trip.Status status;
    @Shadow
    private void retire() {}
    @Shadow
    private void drive() {}
    @Shadow public abstract List<ConsentItem> consentNeeded();
    @Shadow public abstract boolean plannedFall();

    @Shadow private BlockPos toward;
    @Shadow private Threats threats;
    @Shadow
    private void fail(String message, FailureType type) {}
    @Unique private final JourneyGuard strata$fallback = new JourneyGuard();
    @Unique private JourneyGuard strata$guard;
    @Unique private long strata$started;
    @Unique private boolean strata$urgent;
    @Unique private long strata$navNs;

    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "tick",
            at = @At(value = "INVOKE",
                    target =
                            "Lcom/dwinovo/numen/pathing/api/Navigation;tick()Lcom/dwinovo/numen/pathing/api/NavStatus;")
            )
    private com.dwinovo.numen.pathing.api.NavStatus strata$watch(Navigation nav,
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<com.dwinovo.numen.pathing.api.NavStatus> call) {
        if (player.isCreative() || player.isSpectator()) return call.call(nav);
        long start = System.nanoTime();
        var review = new RouteReview(player);
        var result = review.during(() -> strata$guard == null ? call.call(nav)
                : strata$guard.observing(() -> call.call(nav)));
        strata$navNs = System.nanoTime()-start;
        player.state(DriverTimings.class, DriverTimings::new).record(player.getUUID(),strata$navNs);
        if (review.refusal != null) fail(review.refusal, FailureType.NO_PATH);
        return result;
    }

    @Inject(method = "drive", at = @At("HEAD"))
    private void strata$route(CallbackInfo ci) {
        if (player.isCreative() || player.isSpectator() || travel != Travel.WALK)
            return;
        var task = CompanionTickDispatcher.currentTaskFor(player.getUUID());
        strata$urgent = BodySchedule.of(player).combat()
                || task != null && "strata.vex.retreat".equals(task.getToolName());
        strata$guard = task == null || strata$urgent ? strata$fallback : JourneyGuard.forTask(task, toward);
        threats = new ThreatField.Port(player, strata$urgent, strata$guard.avoid,strata$guard.blocked);
    }

    @Unique private long strata$lastTick = Long.MIN_VALUE;
    @Unique private boolean strata$landing;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void strata$landBeforeReplanning(CallbackInfoReturnable<Trip.Status> callback) {
        if (player.isCreative() || player.isSpectator() || travel != Travel.WALK || status != Trip.Status.RUNNING || !consentNeeded().isEmpty()) {
            return;
        }
        strata$navNs = 0;
        strata$started = System.nanoTime();
        long now = player.level().getGameTime();
        boolean resumed = strata$lastTick != now && strata$lastTick != now - 1;
        strata$lastTick = now;
        boolean supported = player.onGround() || player.isInWater() || player.onClimbable() || player.isPassenger()
                || player.isFallFlying() || player.getAbilities().flying;
        if (resumed && !supported) {
            strata$landing = true;
        }
        if (!strata$landing && !(resumed && navigation != null)) {
            if (navigation != null && strata$guard != null && supported && !plannedFall()) {
                String verdict = strata$guard.check(player, navigation, toward, strata$urgent, materials);
                if (verdict != null) {
                    StrataMod.LOG.info("[strata-route] target={} result={}", toward, verdict);
                    seed = null;
                    if (verdict.equals("replan")) {
                        retire();
                        drive();
                        callback.setReturnValue(Trip.Status.RUNNING);
                    } else {
                        fail(verdict, FailureType.NO_PATH);
                        callback.setReturnValue(Trip.Status.FAILED);
                    }
                }
            }
            return;
        }
        if (!supported) {
            player.controls().releaseAll();
            callback.setReturnValue(Trip.Status.RUNNING);
            return;
        }
        strata$landing = false;
        seed = null;
        if (navigation != null) {
            retire();
            drive();
        }
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void strata$walkAndEat(CallbackInfoReturnable<Trip.Status> callback) {
        if (player.isCreative() || player.isSpectator()) return;
        long elapsed = System.nanoTime() - strata$started;
        if (strata$started != 0 && elapsed > 50_000_000 && navigation != null) {
            var journal = navigation.report().journal();
            StrataMod.LOG.warn("[strata-route] tickUs={} driverUs={} adapterUs={} searches={} totalRecheckUs={} replans={}", elapsed / 1000,
                    strata$navNs/1000,(elapsed-strata$navNs)/1000,
                    journal.searches(), journal.recheckNanos() / 1000, journal.replans());
        }
        strata$started = 0;
        if (travel == Travel.WALK && !strata$landing
                && (navigation != null || callback.getReturnValue() == Trip.Status.ARRIVED)) {
            BodySchedule.of(player).walked(player);
            if (callback.getReturnValue() == Trip.Status.RUNNING && !plannedFall()) {
                IdleEatingTask.forBody(player).whileWalking(player);
            }
        }
    }
}
