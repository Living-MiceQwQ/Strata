package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.entity.Reach;
import com.dwinovo.numen.combat.Swing;
import com.dwinovo.numen.nav.Feet;
import com.dwinovo.numen.nav.Trip;
import com.dwinovo.numen.pathing.api.Snapshots;
import com.dwinovo.numen.pathing.plan.Stance;
import com.dwinovo.numen.pathing.plan.WorldView;
import com.dwinovo.numen.pathing.search.Goal;
import com.dwinovo.numen.pathing.search.Goals;
import com.dwinovo.numen.pathing.spec.RouteSpec;
import com.dwinovo.numen.pathing.world.BodyStats;
import com.dwinovo.numen.pathing.world.Kinematics;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Uses Numen's navigation to reach a place where Vex can actually swing. */
final class MeleeApproach {
    private static final int STALLED_TICKS = 100;
    private static final double APPROACH_PROGRESS = 0.5;
    private static final RouteSpec WALK_ONLY = RouteSpec.defaults().edit().consent(false).build();

    private final NumenPlayer body;
    private final LongSet visited = new LongOpenHashSet();
    private final LongSet rejectedStands = new LongOpenHashSet();
    private double closest = Double.POSITIVE_INFINITY;
    private int stalled;
    private BlockPos targetCell;
    private Trip trip;

    MeleeApproach(NumenPlayer body) {
        this.body = body;
    }

    static boolean inReach(NumenPlayer body, LivingEntity target, double range) {
        return body.distanceToSqr(target) <= range * range
                && Reach.reaches(body.getEyePosition(), target.getBoundingBox(), reach(body));
    }

    private static double reach(NumenPlayer body) {
        return Swing.reachOf(body.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE));
    }

    /** Returns false after the approach has run out of routes or stopped making progress. */
    boolean tick(LivingEntity target, double range) {
        double distance = body.distanceTo(target);
        if (visited.add(Feet.cell(body).asLong()) || distance <= closest - APPROACH_PROGRESS) {
            closest = Math.min(closest, distance);
            stalled = 0;
        } else if (++stalled >= STALLED_TICKS) {
            return false;
        }
        BlockPos toward = target.blockPosition();
        if (!toward.equals(targetCell)) {
            rejectedStands.clear();
            targetCell = toward;
        }
        BodyStats stats = Snapshots.stats(body);
        Goal reach = Goals.touch(target.getBoundingBox(), stats, reach(body));
        Vec3 targetEye = target.getEyePosition();
        LongSet excluded = new LongOpenHashSet(rejectedStands);
        if (distance <= range + 1) {
            Feet here = Feet.of(body);
            if (here != null) {
                BlockPos node = here.node();
                Vec3 eye = stats.eye(node.getX(), here.stance().feetY(), node.getZ());
                // Numen's empty-route fallback tests containment before it checks visibility.
                if (!clearSight(body.level(), eye, targetEye)) {
                    excluded.add(node.asLong());
                }
            }
        }
        Goal goal = new SwingPosition(reach, stats, target.position(), targetEye,
                range * range, LongSet.of(excluded.toLongArray()));
        if (trip == null) {
            trip = Trip.to(body, goal, WALK_ONLY, toward);
        } else {
            trip.retarget(goal, toward);
        }
        return switch (trip.tick()) {
            case RUNNING -> true;
            case FAILED -> false;
            case ARRIVED -> {
                // The real body and live target can differ from the planned stance.
                Feet stand = Feet.of(body);
                rejectedStands.add((stand == null ? Feet.cell(body) : stand.node()).asLong());
                stop();
                yield true;
            }
        };
    }

    void stop() {
        if (trip != null) {
            trip.stop();
            trip = null;
        }
    }

    private static boolean clearSight(BlockGetter world, Vec3 eye, Vec3 targetEye) {
        return world.clip(new ClipContext(eye, targetEye,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()))
                .getType() == HitResult.Type.MISS;
    }

    private record SwingPosition(Goal reach, BodyStats body, Vec3 target, Vec3 targetEye,
                                 double rangeSquared, LongSet rejectedStands) implements Goal {
        @Override
        public boolean contains(int x, int y, int z, Stance stance) {
            return !rejectedStands.contains(BlockPos.asLong(x, y, z))
                    && target.distanceToSqr(x + 0.5, stance.feetY(), z + 0.5) <= rangeSquared
                    && reach.contains(x, y, z, stance);
        }

        @Override
        public double arrival(WorldView level, int x, int y, int z, Stance stance) {
            return clearSight(level, body.eye(x, stance.feetY(), z), targetEye) ? 0 : Double.POSITIVE_INFINITY;
        }

        @Override
        public double estimate(int x, int y, int z, Kinematics.Pace pace) {
            return reach.estimate(x, y, z, pace);
        }

        @Override
        public LongSet endCells() {
            return reach.endCells();
        }

        @Override
        public Heights heights() {
            return reach.heights();
        }

        @Override
        public Anchor anchor(Vec3 from) {
            return reach.anchor(from);
        }

        @Override
        public String toString() {
            return "swing at " + target;
        }
    }
}
