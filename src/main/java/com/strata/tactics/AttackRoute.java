package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.nav.*;
import com.dwinovo.numen.pathing.api.*;
import com.dwinovo.numen.pathing.search.*;
import com.dwinovo.numen.pathing.spec.RouteSpec;
import com.strata.StrataMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** A single order alternates between Vex and an enhanced Numen trip. All entity reads are on the server. */
final class AttackRoute {
    private final AttackProgress progress = new AttackProgress();
    private final Set<BlockPos> rejected = new HashSet<>();
    private final Set<BlockPos> advanced = new HashSet<>();
    private Vec3 last, planned;
    private Goal goal;
    private RouteSpec spec;
    private Planning search;
    private Trip trip;
    private int waits, attempts;
    int mined, placed;
    private boolean priced;
    private BlockPos next;
    private long lastCheck;
    private String failure;
    String failure() { return failure; }

    void stop() {
        if (search != null) search.cancel();
        if (trip != null) {
            for (var report : trip.stop()) for (var edit : report.ledger().entries()) {
                if (edit instanceof com.dwinovo.numen.pathing.drive.EditLedger.Dug) mined++;
                if (edit instanceof com.dwinovo.numen.pathing.drive.EditLedger.Placed) placed++;
            }
        }
        search = null;
        trip = null;
        next = null;
    }

    private boolean fail(String reason) {
        failure = reason;
        stop();
        return true;
    }

    private boolean defer(NumenPlayer b, LivingEntity e, String why) {
        EndermanWatch.of(b).defer(b,e);
        return fail("Enderman " + e.getUUID() + " is alive and targeting you. Stopped active pursuit ("
                + why + "). Normal scheduling resumed. Self-defense can handle its return. Watching for 10 seconds.");
    }

    // true means the order must not also run the native controller this tick.
    boolean moving(NumenPlayer b, LivingEntity e) {
        if (CombatTargets.of(e) == CombatTargets.HOLD) { stop(); return false; }
        long now = b.level().getGameTime();
        boolean locked = e instanceof EnderMan m && AutomaticThreats.targetOf(m) == b;
        boolean jumped = last != null && last.distanceToSqr(e.position()) > 16;
        boolean invalid = planned != null && planned.distanceToSqr(e.position()) > 6.25;
        last = e.position();
        if (jumped || invalid) {
            stop();
            priced = false;
            rejected.clear();
            planned = null;
        }
        double gap = Math.sqrt(e.getBoundingBox().distanceToSqr(b.getEyePosition()));
        boolean step = false;
        if (trip != null && !trip.remaining().isEmpty()) {
            BlockPos dest = trip.remaining().getFirst().maneuver().to();
            if (next != null && !next.equals(dest) && next.distToCenterSqr(b.position()) < 4)
                step = advanced.add(next);
            next = dest;
        }
        int hit = e.getLastHurtByMob() == b ? e.getLastHurtByMobTimestamp() : -1;
        int idle = progress.observe(gap, hit, jumped, step);
        if (progress.exhausted()) return fail("attack_stalled: no hit or useful approach for " + idle
                + " active ticks, gap=" + Math.round(gap) + ", target=" + e.getUUID());
        boolean busy = trip != null || search != null;
        boolean melee = StrikePoint.melee(b,e) != null;
        boolean shot = false;
        if (!melee && busy && now >= lastCheck + 3 && CombatTargets.of(e) == CombatTargets.NORMAL) {
            lastCheck = now;
            int slot = RangedSupport.available(b);
            shot = slot >= 0 && b.hasLineOfSight(e)
                    && b.distanceTo(e) <= RangedTactics.MAX_BOW_RANGE
                    && RangedSupport.canShoot(b, e);
        }
        if (melee || shot) {
            if (busy) StrataMod.LOG.info("[strata-attack] target={} resume={} idle={}",
                    e.getUUID(),melee ? "melee" : "shot",idle);
            stop();
            return false;
        }
        if (idle == 0) attempts = 0;
        if (!busy && !progress.reroute() && !jumped && !(locked && !priced)) return false;
        if (!busy) {
            if (!b.onGround() && !b.isInWater()) return false;
            if (attempts >= 2 && idle >= 50) return fail("No usable attack position after two approaches");
            CombatEngagement.of(b).end(e.getUUID());
            b.controls().stop();
            b.controls().release(com.dwinovo.numen.api.entity.Controls.Key.JUMP);
            planned = e.position();
            goal = stands(b,e);
            if (goal == null) return fail("No loaded attack stance");
            spec = Walking.spec(b.level()).edit().changes(true).alterBudget(RouteSpec.UNLIMITED).consent(false).build();
            search = CompanionPorts.navigator(b,CompanionPorts.dangers(b),ThrowawayBlocks.factory())
                    .plan(PlanQuery.of(goal,spec));
            waits = 0;
            StrataMod.LOG.info("[strata-attack] target={} gap={} idle={} planning",e.getUUID(),gap,idle);
        }
        if (search != null) {
            PlanResult result = search.poll();
            if (result == null) return ++waits > 60 ? fail("Attack position search timed out") : true;
            search = null;
            Route route = result.route();
            Route estimate = route == null ? result.partial() : route;
            double ticks = estimate == null ? 0 : estimate.legs().stream().mapToDouble(Route.Leg::ticks).sum();
            if (AttackProgress.defer(locked,ticks,result.outcome() instanceof com.dwinovo.numen.pathing.api.Outcome.NoRoute))
                return defer(b,e,ticks <= 100 ? "no route" : "approach would take at least " + Math.ceil(ticks)/20 + " s");
            if (route == null && result.partial() == null) return fail("No route to attack position: " + result.outcome());
            priced = locked;
            attempts++;
            trip = route == null ? Trip.to(b,goal,spec,e.blockPosition()) : Trip.following(b,goal,spec,route,e.blockPosition());
            StrataMod.LOG.info("[strata-attack] target={} approachTicks={} stand={}",e.getUUID(),ticks,estimate.end());
        }
        var state = trip.tick();
        if (state == Trip.Status.FAILED && locked && trip.outcome() instanceof com.dwinovo.numen.pathing.api.Outcome.NoRoute)
            return defer(b,e,"no route");
        if (state == Trip.Status.FAILED) return fail("Attack approach: " + trip.failReason());
        if (state == Trip.Status.ARRIVED) {
            rejected.add(Feet.cell(b));
            stop();
        }
        return true;
    }

    private Goal stands(NumenPlayer b, LivingEntity e) {
        List<Goal> candidates = new ArrayList<>();
        var box = e.getBoundingBox();
        var center = e.blockPosition();
        boolean ranged = CombatTargets.of(e) == CombatTargets.NORMAL && RangedSupport.available(b) >= 0;
        // A single multi-goal search compares the actual cost of melee and shooting stands.
        for (int dy : new int[]{0,1,-1}) for (int dx=-2;dx<=2;dx++) for (int dz=-2;dz<=2;dz++) {
            var pos = center.offset(dx,dy,dz);
            if (dx==0 && dz==0 || rejected.contains(pos) || !b.level().hasChunkAt(pos)) continue;
            Vec3 eye = Vec3.atBottomCenterOf(pos).add(0,b.getEyeHeight(),0);
            // Adjacent occupied cells can be excavated by the planner before the final line check.
            if (Math.abs(dx)+Math.abs(dz)==1 && dy==0
                    || StrikePoint.find(b,eye,box,b.entityInteractionRange()) != null) candidates.add(Goals.at(pos));
        }
        if (ranged) {
            double yaw = Math.atan2(b.getZ()-e.getZ(),b.getX()-e.getX());
            for (int radius : new int[]{6,12,20,30,44,58}) for (int i=0;i<12;i++) {
                double a = yaw + i*Math.PI/6;
                BlockPos pos = center.offset((int)Math.round(radius*Math.cos(a)),0,(int)Math.round(radius*Math.sin(a)));
                if (!rejected.contains(pos) && b.level().hasChunkAt(pos)
                        && StrikePoint.clear(b,Vec3.atBottomCenterOf(pos).add(0,b.getEyeHeight(),0),box.getCenter()))
                    candidates.add(Goals.at(pos));
            }
        }
        return candidates.isEmpty() ? null : Goals.anyOf(candidates);
    }
}
