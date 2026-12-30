package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.combat.Haven;
import com.dwinovo.numen.combat.Menace;
import com.strata.navigation.SurvivalPolicy;
import com.strata.navigation.EmergencyPillar;
import com.strata.navigation.ThreatField;
import com.strata.tactics.Breakout;
import com.strata.tactics.TacticalSettings;
import com.strata.tactics.VexTargeting;
import com.dwinovo.numen.nav.Trip;
import com.dwinovo.numen.nav.Walking;
import com.dwinovo.numen.pathing.spec.RouteSpec;
import com.strata.StrataMod;
import com.strata.survival.IdleEatingTask;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.strata.tactics.AutomaticThreats;
import com.strata.tactics.CombatEngagement;
import com.strata.tactics.RetreatTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.stream.Stream;

@Mixin(targets = "com.dwinovo.numen.task.chain.FleeChain", remap = false)
abstract class NumenFleeMixin {
    @Shadow private boolean fleeing;
    @Unique private boolean strata$preciseHaven;
    @Unique private final com.strata.tactics.RetreatDefense strata$hands = new com.strata.tactics.RetreatDefense();
    @Unique private List<Mob> strata$pursuedBy = List.of();

    @Inject(method = "chasers", at = @At("HEAD"), cancellable = true)
    private static void strata$chasingThreats(NumenPlayer body, CallbackInfoReturnable<List<Mob>> callback) {
        callback.setReturnValue(AutomaticThreats.pursuers(body));
    }

    @Inject(method = "mustBreakOff", at = @At("RETURN"), cancellable = true)
    private static void strata$retreatFromUnanswerableThreats(
            NumenPlayer body, CallbackInfoReturnable<Boolean> callback) {
        List<Mob> threats = AutomaticThreats.pursuers(body);
        if (strata$danger(body, threats)
                || threats.stream().anyMatch(mob -> AutomaticThreats.forcesRetreat(body, mob))) {
            callback.setReturnValue(true);
        } else if (!threats.isEmpty() && !Menace.outmatched(body)
                && threats.stream().allMatch(AutomaticThreats::hasRangedAttack)) {
            callback.setReturnValue(false);
        }
    }

    @Shadow private Trip nav;
    @Shadow private BlockPos haven;
    @Shadow private int retreatFailures;
    @Shadow
    private void stopNav() {}
    @Shadow
    private void done(NumenPlayer player, boolean beaten) {}
    @Unique private final com.strata.tactics.RetreatProgress strata$progress = new com.strata.tactics.RetreatProgress();
    @Unique private long strata$routeLease;
    @Unique private final Breakout strata$local = new Breakout();
    @Unique private final SurvivalPolicy.Grace strata$grace = new SurvivalPolicy.Grace();
    @Unique private long strata$pillarUntil, strata$pillarRetry;
    @Unique private long strata$highUntil, strata$localFailed, strata$routeFailed;
    @Unique private String strata$mode = "idle";

    @Unique
    private static boolean strata$danger(NumenPlayer body, List<Mob> mobs) {
        if (mobs.isEmpty())
            return false;
        if (body.getHealth() < 0.3 * body.getMaxHealth() || ThreatField.takingHeavyDamage(body))
            return true;
        if (mobs.stream().filter(m -> m.distanceToSqr(body) < 12).count() >= 2)
            return true;
        var field = ThreatField.sample(body);
        double hit = field.danger(body.level(), body.getX(), body.getY(), body.getZ(), 5, List.of());
        return hit >= Math.min(9, field.hp() * 0.8) || body.hurtTime > 0 && hit >= field.hp() * 0.5;
    }

    @Unique
    private void strata$mode(NumenPlayer body, String next) {
        if (strata$mode.equals(next))
            return;
        long now = body.level().getGameTime();
        String reason = strata$pursuedBy.isEmpty() ? "disengaged"
                : now < strata$routeFailed         ? "route_failed"
                : now < strata$localFailed         ? "local_failed"
                : now < strata$highUntil           ? "high_risk"
                                                   : "pursuit";
        StrataMod.LOG.info("[strata-retreat] {} -> {} hp={} pursuers={} using={} shield={} reason={} tick={}",
                strata$mode, next, body.getHealth(), strata$pursuedBy.size(), body.isUsingItem(), body.isBlocking(),
                reason, now);
        strata$mode = next;
    }

    @Inject(method = "canRun", at = @At("HEAD"), cancellable = true)
    private void strata$maintain(NumenPlayer body, CallbackInfoReturnable<Boolean> result) {
        if (body.isCreative() || body.isSpectator()) {
            if (fleeing) {
                strata$hands.release(body);
                done(body, false);
                strata$mode(body, "safe");
                strata$grace.done(body.level().getGameTime(), true);
                strata$highUntil = strata$routeFailed = strata$localFailed = 0;
            }
            result.setReturnValue(false);
            return;
        }
        if (!fleeing)
            return;
        strata$pursuedBy = strata$retreatThreats(body);
        long now = body.level().getGameTime();
        if (strata$grace.done(now, !strata$pursuedBy.isEmpty() || body.hurtTime > 0)) {
            strata$hands.release(body);
            done(body, true);
            strata$mode(body, "safe");
            strata$grace.done(now, true);
            strata$highUntil = strata$routeFailed = strata$localFailed = 0;
            result.setReturnValue(false);
        } else
            result.setReturnValue(true);
    }

    @Shadow private List<String> fledFrom;
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void strata$choose(NumenPlayer body, CallbackInfoReturnable<TaskState> result) {
        if (!fleeing) {
            fleeing = true;
            strata$progress.reset();
            strata$routeLease=0;
            strata$pursuedBy = AutomaticThreats.pursuers(body);
            com.strata.navigation.ReturnRisk.of(body).retreat(body,strata$pursuedBy);
            fledFrom = strata$pursuedBy.stream().map(com.dwinovo.numen.api.sdk.EntityLabel::shown).toList();
        }
        long now = body.level().getGameTime();
        strata$pursuedBy = strata$retreatThreats(body);
        if (strata$pillarUntil > 0) {
            if (nav != null && now < strata$pillarUntil && !strata$pursuedBy.isEmpty()
                    && strata$pursuedBy.stream().noneMatch(EmergencyPillar::unsafe)
                    && nav.tick() == Trip.Status.RUNNING) {
                result.setReturnValue(TaskState.RUNNING);
                return;
            }
            stopNav();
            strata$pillarUntil = 0;
            haven = null;
        }
        if (strata$pursuedBy.isEmpty()) {
            strata$hands.release(body);
            strata$progress.reset();
            strata$mode(body, "grace");
            if (nav == null || !strata$safer(body) || nav.tick() != Trip.Status.RUNNING) {
                stopNav();
                haven = null;
                body.controls().releaseAll();
                IdleEatingTask.forBody(body).whileWalking(body);
            }
            result.setReturnValue(TaskState.RUNNING);
            return;
        }
        if (strata$progress.stalled(now,body.getX(),body.getY(),body.getZ())) {
            if (strata$progress.firstReport()) {
                var task=com.dwinovo.numen.api.task.CompanionTickDispatcher.currentTaskFor(body.getUUID());
                if (task instanceof com.strata.tactics.VexOrderRecord order) order.blockedUnderThreat();
            }
            if (nav!=null) { stopNav(); haven=null; }
            strata$defend(body);
            result.setReturnValue(TaskState.RUNNING);
            return;
        }
        if (nav!=null && now<strata$routeLease && (nav.remaining().isEmpty() || strata$safer(body))) return;
        if (strata$danger(body, strata$pursuedBy))
            strata$highUntil = now + SurvivalPolicy.RETRY;
        if ((now < strata$highUntil || now < strata$routeFailed) && strata$tryLocal(body, now)) {
            result.setReturnValue(TaskState.RUNNING);
            return;
        }
        if (now < strata$routeFailed) {
            strata$defend(body);
            result.setReturnValue(TaskState.RUNNING);
            return;
        }
        if (nav==null) strata$routeLease=now+20;
        strata$mode(body, "numen");
    }

    @Unique
    private boolean strata$safer(NumenPlayer body) {
        var route = nav.remaining();
        if (route.isEmpty())
            return false;
        var field = ThreatField.sample(body);
        double current = field.danger(body.level(), body.getX(), body.getY(), body.getZ(), 0, List.of());
        if (current < 0.25)
            return false;
        var step = route.getFirst();
        BlockPos p = step.maneuver().to();
        return field.danger(
                       body.level(), p.getX() + 0.5, p.getY(), p.getZ() + 0.5, step.ticks(), step.maneuver().edits())
                < current;
    }

    @Unique
    private boolean strata$tryLocal(NumenPlayer body, long now) {
        if (body.isInWater() || body.isPassenger() || body.isFallFlying() || body.isInLava() || body.onClimbable())
            return false;
        if (now < strata$localFailed || strata$pursuedBy.isEmpty())
            return false;
        Mob mob = strata$pursuedBy.getFirst();
        if (nav != null && !nav.remaining().isEmpty()) {
            var step = nav.remaining().getFirst().maneuver();
            if (step.to().getY() > step.from().getY() && step.to().distSqr(mob.blockPosition())
                    > step.from().distSqr(mob.blockPosition())) return false;
        }
        if (!strata$local.move(body, mob)) {
            strata$localFailed = now + SurvivalPolicy.RETRY;
            return false;
        }
        if (nav != null) {
            stopNav();
            haven = null;
            strata$local.resume(body);
        }
        strata$mode(body, "breakout");
        strata$hands.tick(body, strata$pursuedBy);
        return true;
    }

    @Unique
    private void strata$defend(NumenPlayer body) {
        if (nav == null && TacticalSettings.enabled() && body.level().getGameTime() >= strata$pillarRetry) {
            strata$pillarRetry = body.level().getGameTime() + 20;
            nav = EmergencyPillar.start(body, strata$pursuedBy);
            if (nav != null) {
                strata$hands.release(body);
                strata$pillarUntil = strata$pillarRetry + 40;
                strata$pillarRetry += 180;
                strata$mode(body, "pillar");
                return;
            }
        }
        strata$mode(body, "cornered");
        body.controls().releaseAll();
        // Keep an already raised shield intact across retreat/breakout/cornered transitions.
        if (body.isBlocking() || strata$hands.holding()) {
            strata$hands.tick(body, strata$pursuedBy);
            if (body.isBlocking() || strata$hands.holding()) {
                return;
            }
        }
        if (TacticalSettings.enabled())
            for (Mob mob : strata$pursuedBy) {
                if (VexTargeting.admits(body, mob, false) && Permission.judge(body, Action.attack(mob)).allowed()) {
                    CombatEngagement.of(body).tick(mob);
                    return;
                }
            }
    }

    @ModifyConstant(method = "tick", constant = @Constant(intValue = 3))
    private int strata$failFast(int count) {
        return 1;
    }

    @Inject(method = "cornered", at = @At("HEAD"), cancellable = true)
    private void strata$fallback(NumenPlayer body, CallbackInfoReturnable<TaskState> result) {
        stopNav();
        retreatFailures = 0;
        haven = null;
        long now = body.level().getGameTime();
        strata$routeFailed = now + SurvivalPolicy.RETRY;
        if (!strata$tryLocal(body, now))
            strata$defend(body);
        result.setReturnValue(TaskState.RUNNING);
    }

    @Redirect(method = "tick",
            at = @At(value = "INVOKE",
                    target = "Lcom/dwinovo/numen/pathing/spec/RouteSpec;defaults()Lcom/dwinovo/numen/pathing/spec/"
                            + "RouteSpec;"))
    private RouteSpec strata$allowEdits(NumenPlayer body) {
        return Walking.spec(body.level());
    }

    @Redirect(method = "tick",
            at = @At(value = "INVOKE", remap = true,
                    target = "Lcom/dwinovo/numen/combat/Haven;awayFrom(Lnet/minecraft/world/entity/LivingEntity;Ljava/"
                            + "util/List;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos strata$findRetreatGoal(LivingEntity entity, List<Mob> nearby) {
        NumenPlayer body = (NumenPlayer) entity;
        List<Mob> threats = strata$retreatThreats(body);
        if (body.isInWater()) {
            BlockPos waterGoal = RetreatTerrain.waterExit(body, threats);
            if (waterGoal != null) {
                strata$preciseHaven = true;
                return waterGoal;
            }
        }
        strata$preciseHaven = false;
        var field = ThreatField.sample(body);
        BlockPos best = null;
        double minimum = Double.POSITIVE_INFINITY;
        long start = System.nanoTime();
        for (int i = 0; i < 3; i++) {
            BlockPos goal = Haven.awayFrom(body, nearby.isEmpty() ? threats : nearby);
            if (goal == null)
                break;
            var delta = net.minecraft.world.phys.Vec3.atBottomCenterOf(goal).subtract(body.position());
            var ahead = body.position().add(delta.normalize().scale(4));
            double risk = field.danger(body.level(), ahead.x, ahead.y, ahead.z, 16, List.of())
                    + field.danger(body.level(), goal.getX() + 0.5, goal.getY(), goal.getZ() + 0.5,
                            Math.min(100, delta.length() * 4), List.of());
            if (risk < minimum) {
                best = goal;
                minimum = risk;
            }
            if (minimum < 0.1 || ThreatField.overBudget(body, start))
                break;
        }
        ThreatField.charge(body, start);
        return best;
    }

    @ModifyConstant(method = "tick", constant = @Constant(doubleValue = 2.0))
    private double strata$reachTheWaterExit(double normalTolerance) {
        return strata$preciseHaven ? 0.5 : normalTolerance;
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void strata$healWhileFleeing(NumenPlayer body, CallbackInfoReturnable<TaskState> callback) {
        if (!strata$mode.equals("numen"))
            return;
        List<Mob> threats = strata$retreatThreats(body);
        strata$hands.tick(body, threats);
    }

    @Unique
    private List<Mob> strata$retreatThreats(NumenPlayer body) {
        return Stream
                .concat(AutomaticThreats.pursuers(body).stream(),
                        strata$pursuedBy.stream().filter(mob -> strata$stillPursuing(body, mob)))
                .distinct()
                .toList();
    }

    @Unique
    private static boolean strata$stillPursuing(NumenPlayer body, Mob mob) {
        return mob.isAlive() && mob.level() == body.level()
                && mob.distanceToSqr(body) <= Menace.FLEE_DISTANCE * Menace.FLEE_DISTANCE
                && AutomaticThreats.targetOf(mob) == body && AutomaticThreats.canEngage(body, mob);
    }

    @ModifyArg(method = "done",
            at = @At(value = "INVOKE",
                    target = "Lcom/dwinovo/numen/task/reflex/NumenReflexes;report(Lcom/dwinovo/numen/api/entity/"
                            + "NumenPlayer;Lcom/dwinovo/numen/api/task/reflex/Reflex;Ljava/lang/String;Ljava/util/"
                            + "List;)V"),
            index = 2)
    private String strata$describeRetreatEnd(String message) {
        return message.startsWith("broke off and ran") ? "I pulled out of range of the mobs targeting me." : message;
    }
}
