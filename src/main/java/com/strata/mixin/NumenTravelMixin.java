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

import java.util.List;

@Mixin(value = Trip.class, remap = false)
abstract class NumenTravelMixin {
    @Shadow @Final private NumenPlayer player;
    @Shadow private Navigation navigation;
    @Shadow private Travel travel;
    @Shadow private Route seed;
    @Shadow private Trip.Status status;
    @Shadow private void retire() {}
    @Shadow private void drive() {}
    @Shadow public abstract List<ConsentItem> consentNeeded();
    @Shadow public abstract boolean plannedFall();

    @Unique private long strata$lastTick = Long.MIN_VALUE;
    @Unique private boolean strata$landing;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void strata$landBeforeReplanning(CallbackInfoReturnable<Trip.Status> callback) {
        if (travel != Travel.WALK || status != Trip.Status.RUNNING || !consentNeeded().isEmpty()) {
            return;
        }
        long now = player.level().getGameTime();
        boolean resumed = strata$lastTick != now && strata$lastTick != now - 1;
        strata$lastTick = now;
        boolean supported = player.onGround() || player.isInWater() || player.onClimbable()
                || player.isPassenger() || player.isFallFlying() || player.getAbilities().flying;
        if (resumed && !supported) {
            strata$landing = true;
        }
        if (!strata$landing && !(resumed && navigation != null)) {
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
        if (travel == Travel.WALK && !strata$landing && (navigation != null || callback.getReturnValue() == Trip.Status.ARRIVED)) {
            BodySchedule.of(player).walked(player);
            if (callback.getReturnValue() == Trip.Status.RUNNING && !plannedFall()) {
                IdleEatingTask.forBody(player).whileWalking(player);
            }
        }
    }
}
