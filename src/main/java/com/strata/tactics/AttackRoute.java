package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.nav.*;
import com.dwinovo.numen.pathing.api.Report;
import com.dwinovo.numen.pathing.drive.EditLedger;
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
    private ApproachPlan search;
    private Trip trip;
    private int attempts, reportIndex, editIndex;
    private long retargetAt;
    private boolean evaluated;
    int mined, placed;
    private final Set<BlockPos> changed = new HashSet<>();
    private boolean editProgress;
    private Vec3 unreachable;
    private BlockPos unreachableFrom;
    private final Set<BlockPos> supports = new HashSet<>();
    private boolean waitingForImpact;
    private long retryAt, threatenedUntil, flankUntil;
    private Vec3 previousBody;
    private long settleUntil;
    private net.minecraft.world.entity.projectile.arrow.AbstractArrow pending;

    void launched(long now, net.minecraft.world.entity.projectile.arrow.AbstractArrow arrow,
                  net.minecraft.world.entity.Entity target) {
        if (waitingForImpact || arrow.getDeltaMovement().dot(target.position().subtract(arrow.position())) <= 0) return;
        pending = arrow;
        settleUntil = now + Math.min(40, 3 + (long)Math.ceil(arrow.distanceTo(target)
                / Math.max(.1, arrow.getDeltaMovement().length())));
    }

    final BowRelease bow = new BowRelease();

    void contacted(NumenPlayer body, net.minecraft.world.entity.projectile.Projectile arrow,
                   net.minecraft.world.phys.HitResult hit) {
        if (pending != arrow) return;
        pending = null;
        bow.contact(body,hit);
    }

    private final PrecisionShot sniper = new PrecisionShot();

    void edited(BlockPos pos, boolean dug) {
        if (dug) mined++; else placed++;
        if (!changed.add(pos.immutable())) return;
        if (dug) editProgress = true;
        else supports.add(pos.immutable());
    }
    private BlockPos next;
    private String failure;
    String failure() { return failure; }

    void stop() {
        sniper.cancel();
        if (search != null) search.cancel();
        if (trip != null) collect(trip.stop());
        reportIndex = editIndex = 0;
        search = null;
        trip = null;
        next = null;
        planned = null;
    }

    // Reports include the live segment. Consume its suffix once, including the final stop.
    private void collect(List<Report> reports) {
        while (reportIndex < reports.size()) {
            var entries = reports.get(reportIndex).ledger().entries();
            while (editIndex < entries.size()) {
                var edit = entries.get(editIndex++);
                if (edit instanceof EditLedger.Dug) edited(edit.pos(),true);
                if (edit instanceof EditLedger.Placed) edited(edit.pos(),false);
            }
            if (reportIndex + 1 == reports.size()) break;
            reportIndex++;
            editIndex = 0;
        }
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
    boolean moving(NumenPlayer b, LivingEntity e, long remaining) {
        if (CombatTargets.of(e) == CombatTargets.HOLD) { stop(); return false; }
        long now = b.level().getGameTime();
        boolean locked = e instanceof EnderMan m && AutomaticThreats.targetOf(m) == b;
        boolean jumped = last != null && last.distanceToSqr(e.position()) > 16;
        last = e.position();
        double gap = Math.sqrt(e.getBoundingBox().distanceToSqr(b.getEyePosition()));
        boolean moved = planned != null && planned.distanceToSqr(last) > 6.25;
        if (jumped || moved) {
            unreachable = null;
            rejected.clear();
        }
        if (search != null) search.poll(now);
        if (trip != null) collect(trip.reports());
        boolean step = false;
        var route = trip == null ? List.<Route.Leg>of() : trip.remaining();
        if (!route.isEmpty()) {
            BlockPos dest = route.getFirst().maneuver().to();
            if (next != null && !next.equals(dest) && next.distToCenterSqr(b.position()) < 4)
                step = advanced.add(next);
            next = dest;
        }
        int hit = e.getLastHurtByMob() == b ? e.getLastHurtByMobTimestamp() : -1;
        Vec3 position = b.position();
        double ownDelta = 0;
        if (previousBody != null) {
            Vec3 motion = position.subtract(previousBody);
            if (motion.lengthSqr() > 16) jumped = true;
            else if (b.hurtTime == 0) {
                double before = Math.sqrt(e.getBoundingBox().distanceToSqr(previousBody.add(0,b.getEyeHeight(),0)));
                ownDelta = before - gap;
            }
            Vec3 toward = e.position().subtract(position).normalize();
            if (motion.horizontalDistance() > .08 && Math.abs(motion.dot(toward)) < .6 * motion.length()) {
                flankUntil = now + 4;
            }
        }
        previousBody = position;
        if (b.onGround() && supports.remove(b.getOnPos())) editProgress = true;
        int idle = progress.pursuit(gap, ownDelta, hit, jumped, step || editProgress);
        editProgress = false;
        if (idle == 0) {
            pending = null;
            waitingForImpact = false;
            unreachable = null;
            attempts = 0;
            evaluated = false;
            if (trip == null) stop();
        }
        if (b.hurtTime > 0) threatenedUntil = now + 12;
        if (trip == null && !progress.reroute() && !locked) return false;

        boolean melee = StrikePoint.melee(b,e) != null;
        boolean shot = !melee && CombatTargets.of(e) == CombatTargets.NORMAL
                && b.distanceTo(e) <= vexbot.bot.ai.RangedController.MAX_RANGE && b.hasLineOfSight(e)
                && RangedSupport.available(b) >= 0 && !bow.blocked(b,e);
        var engagement = CombatEngagement.of(b);
        boolean inFlight = pending != null && now < settleUntil && pending.isAlive()
                && !((com.strata.mixin.AbstractArrowAccess)pending).strata$isInGround();
        NativeAction action = engagement.action();
        boolean committed = trip == null
                ? sniper.busy(now) || progress.protect(action, now < flankUntil)
                : !b.onGround() && !b.isInWater();
        if (idle == AttackProgress.HANDOFF || idle == AttackProgress.STALLED)
            StrataMod.LOG.info("[strata-attack] body={} target={} idle={} native={} deferred={}",
                    b.getUUID(), e.getUUID(), idle, action, committed || inFlight);
        if (progress.exhausted() && !committed && inFlight) {
            // Do not start another draw while the last arrow can still resolve the order.
            waitingForImpact = true;
            b.controls().stop();
            return true;
        }
        var decision = progress.decide(committed || inFlight, melee || shot, now < threatenedUntil);
        if (decision == AttackProgress.Decision.FINISH)
            return fail("attack_stalled: no useful progress for " + idle + " active ticks, target=" + e.getUUID());
        if (melee || shot || now < threatenedUntil || e.getY() < b.level().getMinY()
                || e.getDeltaMovement().y < -.8 && !e.onGround()) {
            unreachable = null;
            stop();
            return false;
        }
        if (sniper.busy(now)) return sniper.tick(b,e);
        if (trip == null) return approach(b,e,now,remaining,locked,committed || inFlight,moved,gap);
        if (moved && !committed && now >= retargetAt && (step || next == null || !trip.progressing())
                && planned.distanceToSqr(last) > Math.max(6.25, gap * gap * .04)) {
            Goal updated = stands(b,e);
            if (updated != null) {
                trip.retarget(updated,e.blockPosition());
                planned = last;
                retargetAt = now + 20;
            }
        }
        return drive(b,e,locked,now);
    }

    private boolean approach(NumenPlayer b, LivingEntity e, long now, long remaining, boolean locked,
                             boolean committed, boolean moved, double gap) {
        if (now < retryAt || !progress.reroute() && !locked) return false;
        if (committed && (evaluated || !b.onGround())) return false;
        if (remaining < 40) return false;
        if (!committed && unreachable != null && unreachable.distanceToSqr(e.position()) < 1
                && Feet.cell(b).equals(unreachableFrom) && remaining > 150 && gap > vexbot.bot.ai.RangedController.MAX_RANGE
                && CombatTargets.of(e) == CombatTargets.NORMAL && sniper.start(b,e)) {
            unreachable = null;
            CombatEngagement.of(b).end(e.getUUID());
            return sniper.tick(b,e);
        }
        if (!b.onGround() && !b.isInWater()) return false;
        if (planned == null) {
            planned = last;
            goal = stands(b,e);
            if (goal == null) return retry(now);
            spec = Walking.spec(b.level()).edit().changes(true).alterBudget(RouteSpec.UNLIMITED).consent(false).build();
            // Mobile wall stalls rarely reuse a seed. Give the driver the first search.
            if (!evaluated && (locked || committed || !b.horizontalCollision)) {
                evaluated = true;
                search = new ApproachPlan(b,goal,spec,now);
                StrataMod.LOG.info("[strata-attack] target={} planning", e.getUUID());
            }
        }
        if (committed || search != null && search.pending()) return false;
        var estimate = search == null || moved ? ApproachPlan.Estimate.NONE : search.estimate(b,now);
        if (AttackProgress.defer(locked,estimate.ticks(),estimate.impossible()))
            return defer(b,e,estimate.impossible() ? "no route" : "estimated approach " + Math.ceil(estimate.ticks())/20 + " s");
        if (!progress.reroute()) return retry(now);
        if (estimate.impossible()) return noRoute(b,now);
        if (moved) {
            goal = stands(b,e);
            if (goal == null) return retry(now);
            planned = last;
        }
        search = null;
        unreachable = null;
        CombatEngagement.of(b).end(e.getUUID());
        b.controls().stop();
        b.controls().release(com.dwinovo.numen.api.entity.Controls.Key.JUMP);
        trip = Trip.prepared(b,goal,spec,estimate.seed(),e.blockPosition());
        retargetAt = now + 20;
        StrataMod.LOG.info("[strata-attack] target={} approachTicks={} seed={}",e.getUUID(),estimate.ticks(),estimate.seed() != null);
        return drive(b,e,locked,now);
    }

    private boolean drive(NumenPlayer b, LivingEntity e, boolean locked, long now) {
        var state = trip.tick();
        if (state == Trip.Status.FAILED && trip.outcome() instanceof com.dwinovo.numen.pathing.api.Outcome.NoRoute
                && planned.distanceToSqr(last) < 1) {
            if (locked) return defer(b,e,"no route");
            noRoute(b,now);
            return true;
        }
        if (state != Trip.Status.RUNNING) {
            rejected.add(Feet.cell(b));
            retry(now);
        }
        return true;
    }

    private boolean noRoute(NumenPlayer b, long now) {
        unreachable = planned;
        unreachableFrom = Feet.cell(b);
        return retry(now);
    }

    private boolean retry(long now) {
        stop();
        retryAt = now + Math.min(40, 10 * ++attempts);
        return false;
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
            for (int radius : new int[]{6,12,20,30}) for (int i=0;i<12;i++) {
                double a = yaw + i*Math.PI/6;
                BlockPos pos = center.offset((int)Math.round(radius*Math.cos(a)),0,(int)Math.round(radius*Math.sin(a)));
                if (!rejected.contains(pos) && !bow.rejects(pos) && b.level().hasChunkAt(pos)
                        && StrikePoint.clear(b,Vec3.atBottomCenterOf(pos).add(0,b.getEyeHeight(),0),box.getCenter()))
                    candidates.add(Goals.at(pos));
            }
        }
        return candidates.isEmpty() ? null : Goals.anyOf(candidates);
    }
}
