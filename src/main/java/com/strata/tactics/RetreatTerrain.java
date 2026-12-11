package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.pathing.api.Snapshots;
import com.dwinovo.numen.pathing.plan.Stance;
import com.dwinovo.numen.pathing.world.BodyStats;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;

/** Finds local cover and water exits; FleeChain still plans and drives every step. */
public final class RetreatTerrain {
    private static final int SWIM_RADIUS = 12;
    private static final int SWIM_DEPTH = 4;
    private static final int SWIM_LIMIT = 900;
    private static final int SHELTER_RADIUS = 6;

    private record WaterCell(BlockPos pos, Stance stance, int steps) {}

    private BlockPos shelter;
    private BlockPos shelterOrigin;
    private Level shelterLevel;
    private long shelterCheckedAt = Long.MIN_VALUE;

    private RetreatTerrain() {}

    public static BlockPos waterExit(NumenPlayer body, List<Mob> threats) {
        BlockPos origin = body.blockPosition();
        if (!water(body, origin) && !water(body, origin.below())) {
            return null;
        }
        if (!water(body, origin)) {
            origin = origin.below();
        }
        BodyStats stats = Snapshots.stats(body);
        var seen = new HashSet<BlockPos>();
        var queue = new ArrayDeque<WaterCell>();
        List<Mob> localThreats = threats.stream().filter(mob -> mob.distanceToSqr(body) <= 24 * 24).toList();
        Stance start = Stance.at(body.level(), stats, origin);
        if (start == null) {
            return null;
        }
        seen.add(origin);
        queue.add(new WaterCell(origin, start, 0));

        double base = safety(body, body.position(), localThreats);
        BlockPos bank = null;
        double bankScore = Double.NEGATIVE_INFINITY;
        BlockPos water = null;
        double waterScore = Double.NEGATIVE_INFINITY;
        int explored = 0;
        while (!queue.isEmpty() && explored++ < SWIM_LIMIT) {
            WaterCell current = queue.removeFirst();
            BlockPos pos = current.pos();
            Vec3 feet = position(pos, current.stance());
            double separation = safety(body, feet, localThreats) - base;
            if (pos.distSqr(origin) >= 4 && separation > 0) {
                double score = separation - current.steps() * 0.16;
                if (score > waterScore) {
                    water = pos;
                    waterScore = score;
                }
            }
            for (Direction direction : Direction.values()) {
                BlockPos next = pos.relative(direction);
                if (Math.abs(next.getY() - origin.getY()) <= SWIM_DEPTH && next.distSqr(origin) <= SWIM_RADIUS * SWIM_RADIUS
                        && water(body, next) && !seen.contains(next)) {
                    Stance stance = Stance.at(body.level(), stats, next);
                    if (stance != null && clear(body, stats, feet.lerp(position(next, stance), 0.5))) {
                        seen.add(next);
                        queue.addLast(new WaterCell(next, stance, current.steps() + 1));
                    }
                }
            }
            if (!water(body, pos.above())) {
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    BlockPos edge = pos.relative(side);
                    for (int rise = 0; rise <= 1; rise++) {
                        BlockPos shore = edge.above(rise);
                        if (!body.level().isLoaded(shore) || !body.level().getFluidState(shore).isEmpty()) {
                            continue;
                        }
                        Stance stance = Stance.at(body.level(), stats, shore);
                        if (stance == null || !stance.grounded() || stance.feetY() - feet.y > 1.01) {
                            continue;
                        }
                        Vec3 dry = position(shore, stance);
                        Vec3 aboveWater = new Vec3(feet.x, Math.max(feet.y, dry.y), feet.z);
                        if (!clear(body, stats, aboveWater) || !clear(body, stats, aboveWater.lerp(dry, 0.5))) {
                            continue;
                        }
                        double escape = safety(body, dry, localThreats) - base;
                        double score = escape - current.steps() * 0.45;
                        if (escape >= 0 && score > bankScore) {
                            bankScore = score;
                            bank = shore;
                        }
                    }
                }
            }
        }
        return bank != null ? bank : water;
    }

    public static BlockPos endermanShelter(NumenPlayer body) {
        RetreatTerrain terrain = body.state(RetreatTerrain.class, RetreatTerrain::new);
        BlockPos origin = body.blockPosition();
        BodyStats stats = Snapshots.stats(body);
        if (sheltered(body, stats, origin)) {
            return null;
        }
        long now = body.level().getGameTime();
        if (body.level() == terrain.shelterLevel && origin.equals(terrain.shelterOrigin)
                && now - terrain.shelterCheckedAt < 20) {
            return terrain.shelter;
        }
        terrain.shelterOrigin = origin;
        terrain.shelterLevel = body.level();
        terrain.shelterCheckedAt = now;
        terrain.shelter = null;
        for (BlockPos cell : BlockPos.withinManhattan(origin, SHELTER_RADIUS, 1, SHELTER_RADIUS)) {
            if (cell.distSqr(origin) <= SHELTER_RADIUS * SHELTER_RADIUS && sheltered(body, stats, cell)) {
                terrain.shelter = cell.immutable();
                break;
            }
        }
        return terrain.shelter;
    }

    private static boolean sheltered(NumenPlayer body, BodyStats stats, BlockPos feet) {
        var level = body.level();
        if (!level.isLoaded(feet) || !level.getFluidState(feet).isEmpty()) {
            return false;
        }
        Stance stance = Stance.at(level, stats, feet);
        if (stance == null || !stance.grounded()) {
            return false;
        }
        BlockPos roof = feet.above(2);
        return roof.getY() - stance.feetY() < 2.9 && level.getBlockState(roof).isCollisionShapeFullBlock(level, roof);
    }

    private static boolean water(NumenPlayer body, BlockPos pos) {
        return body.level().isLoaded(pos) && body.level().getFluidState(pos).is(FluidTags.WATER);
    }

    private static Vec3 position(BlockPos pos, Stance stance) {
        return new Vec3(pos.getX() + 0.5, stance.feetY(), pos.getZ() + 0.5);
    }

    private static boolean clear(NumenPlayer body, BodyStats stats, Vec3 feet) {
        return body.level().noCollision(body, stats.standing().makeBoundingBox(feet));
    }

    private static double safety(NumenPlayer body, Vec3 feet, List<Mob> threats) {
        double closest = 40;
        Vec3 eye = feet.add(0, body.getEyeHeight(), 0);
        for (Mob threat : threats) {
            double distance = feet.distanceTo(threat.position());
            if (distance < 12 && body.level().clip(new ClipContext(eye, threat.getEyePosition(),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, body)).getType() != HitResult.Type.MISS) {
                distance += 4;
            }
            closest = Math.min(closest, distance);
        }
        return closest;
    }
}
