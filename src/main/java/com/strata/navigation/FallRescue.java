package com.strata.navigation;

import com.dwinovo.numen.api.entity.Controls;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.pathing.world.Kinematics;
import com.dwinovo.numen.task.survival.SurvivalDecisions;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Extends the stock MLG reflex with a forecast and a keyboard-only approach to existing water. */
public final class FallRescue {
    private static final int MAX_TICKS = 48;
    private static final double VERTICAL_DRAG = 0.98;
    private static final double EPSILON = 1.0E-5;
    private static final double AIR_DRAG = Kinematics.AIR_DRAG;

    private long evaluatedAt = Long.MIN_VALUE;
    private long mlgWaterGraceUntil = Long.MIN_VALUE;
    private Aim alignment;
    private BlockPos approach;
    private boolean intervening;
    private boolean steering;

    public static FallRescue of(NumenPlayer body) {
        return body.state(FallRescue.class, FallRescue::new);
    }

    public void markWaterReclaiming(NumenPlayer body) {
        mlgWaterGraceUntil = body.level().getGameTime() + 10L;
    }

    public void clearWaterReclaiming() {
        mlgWaterGraceUntil = Long.MIN_VALUE;
    }

    public static boolean reclaimingWater(NumenPlayer body) {
        return of(body).mlgWaterGraceUntil >= body.level().getGameTime();
    }

    public boolean needsClutch(NumenPlayer body, boolean hasCushion) {
        boolean grounded = body.onGround() || body.isInWater() || body.isSwimming() || body.onClimbable()
                || body.isPassenger() || body.isFallFlying() || body.getAbilities().flying || body.isSpectator();
        if (!SurvivalDecisions.mlgTriggered(grounded, body.getDeltaMovement().y, hasCushion)) {
            clear();
            return false;
        }
        long now = body.level().getGameTime();
        if (now == evaluatedAt) {
            return intervening;
        }
        evaluatedAt = now;
        Forecast forecast = new Forecast(body);
        // Hold control while aligning. Releasing it as soon as the projected path first becomes safe
        // would let the interrupted task steer away from the pool on the next tick.
        alignment = approach == null ? null : forecast.toward(approach);
        if (alignment != null) {
            intervening = true;
        } else if (forecast.coastingWater() != null) {
            approach = null;
            intervening = false;
        } else {
            alignment = forecast.reachableWater();
            approach = alignment == null ? null : alignment.water();
            intervening = true;
        }
        return intervening;
    }

    public boolean steer(NumenPlayer body) {
        if (alignment == null) {
            if (steering) {
                body.controls().stop();
                steering = false;
            }
            return false;
        }
        steering = true;
        body.controls().releaseAll();
        Vec3 direction = alignment.direction();
        if (direction.lengthSqr() > 0) {
            body.look().faceToward(body.getX() + direction.x, body.getZ() + direction.z);
            body.controls().press(Controls.Key.FORWARD);
        }
        return true;
    }

    public void clear() {
        evaluatedAt = Long.MIN_VALUE;
        alignment = null;
        approach = null;
        intervening = false;
        steering = false;
    }

    private record Aim(BlockPos water, Vec3 direction) {}
    private record Flight(AABB box, Vec3 velocity) {
        Vec3 feet() {
            return new Vec3((box.minX + box.maxX) / 2, box.minY, (box.minZ + box.maxZ) / 2);
        }
    }
    private record Step(Flight next, BlockPos water, boolean stopped) {}

    private static final class Forecast {
        private final NumenPlayer body;
        private final Level level;
        private final Flight start;
        private final double gravity;
        private final double reduction;
        private final double acceleration;
        private final Map<Long, ChunkAccess> chunks = new HashMap<>();

        Forecast(NumenPlayer body) {
            this.body = body;
            this.level = body.level();
            this.start = new Flight(body.getBoundingBox(), body.getDeltaMovement());
            this.gravity = body.isNoGravity() ? 0 : body.hasEffect(MobEffects.SLOW_FALLING)
                    ? Math.min(body.getGravity(), 0.01) : body.getGravity();
            double sneak = body.isCrouching() || body.isVisuallyCrawling()
                    ? body.getAttributeValue(Attributes.SNEAKING_SPEED) : 1;
            this.reduction = sneak * (body.isUsingItem() ? 0.2 : 1);
            this.acceleration = Kinematics.airAcceleration(false) * reduction;
        }

        BlockPos coastingWater() {
            Flight flight = start;
            for (int tick = 0; tick < MAX_TICKS; tick++) {
                Step step = advance(flight, tick == 0 ? heldInput() : Vec3.ZERO);
                if (step.stopped()) {
                    return step.water();
                }
                flight = step.next();
            }
            return null;
        }

        private Vec3 heldInput() {
            Controls keys = body.controls();
            int forward = (keys.held(Controls.Key.FORWARD) ? 1 : 0) - (keys.held(Controls.Key.BACK) ? 1 : 0);
            int left = (keys.held(Controls.Key.LEFT) ? 1 : 0) - (keys.held(Controls.Key.RIGHT) ? 1 : 0);
            Vec3 input = new Vec3(left, 0, forward).scale(0.98 * reduction);
            if (input.lengthSqr() > 1) {
                input = input.normalize();
            }
            return input.yRot(-body.getYRot() * Mth.DEG_TO_RAD)
                    .scale(Kinematics.airAcceleration(body.isSprinting()) / 0.98);
        }

        Aim toward(BlockPos target) {
            FluidState water = fluid(target);
            if (!water.is(FluidTags.WATER)) {
                return null;
            }
            double surface = target.getY() + water.getHeight(level, target);
            Flight flight = start;
            Vec3 first = Vec3.ZERO;
            for (int tick = 0; tick < MAX_TICKS; tick++) {
                Vec3 feet = flight.feet();
                int remaining = Kinematics.ticksToLand(feet.y, flight.velocity().y, surface, gravity, MAX_TICKS - tick);
                // Minecraft clips downward motion before applying horizontal motion in each tick.
                // Have the center over the water one tick before reaching its surface.
                double influence = coastFactor(Math.max(1, remaining - 1));
                Vec3 velocity = flight.velocity();
                Vec3 error = new Vec3(target.getX() + 0.5 - feet.x - velocity.x * influence, 0,
                        target.getZ() + 0.5 - feet.z - velocity.z * influence);
                Vec3 direction = error.lengthSqr() > Mth.square(acceleration * influence / 2) ? error.normalize() : Vec3.ZERO;
                if (tick == 0) {
                    first = direction;
                }
                Step step = advance(flight, direction.scale(acceleration));
                if (step.stopped()) {
                    return target.equals(step.water()) ? new Aim(target, first) : null;
                }
                flight = step.next();
            }
            return null;
        }

        Aim reachableWater() {
            Vec3 center = start.feet();
            Vec3 drift = start.velocity();
            double reach = 0;
            double gainedSpeed = 0;
            int row = Mth.floor(center.y);
            BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
            for (int tick = 0; tick < MAX_TICKS && row >= level.getMinY(); tick++) {
                gainedSpeed += acceleration;
                reach += gainedSpeed;
                gainedSpeed *= AIR_DRAG;
                center = center.add(drift);
                drift = new Vec3(drift.x * AIR_DRAG, (drift.y - gravity) * VERTICAL_DRAG, drift.z * AIR_DRAG);
                while (row >= Math.max(level.getMinY(), Mth.floor(center.y))) {
                    // Only inspect water in columns the current momentum and air acceleration can reach
                    // at this height. Allow the body edge and the next tick's movement at a partial surface.
                    double radius = reach + start.box().getXsize() / 2 + gainedSpeed + drift.horizontalDistance();
                    List<BlockPos> possible = new ArrayList<>();
                    for (int x = Mth.floor(center.x - radius); x <= Mth.floor(center.x + radius); x++) {
                        for (int z = Mth.floor(center.z - radius); z <= Mth.floor(center.z + radius); z++) {
                            if (fluid(cell.set(x, row, z)).is(FluidTags.WATER)) {
                                possible.add(cell.immutable());
                            }
                        }
                    }
                    Vec3 projected = center;
                    possible.sort(Comparator.comparingDouble(pos -> Vec3.atCenterOf(pos).distanceToSqr(projected)));
                    for (BlockPos target : possible) {
                        Aim aim = toward(target);
                        if (aim != null) {
                            return aim;
                        }
                    }
                    row--;
                }
            }
            return null;
        }

        private Step advance(Flight flight, Vec3 input) {
            AABB box = flight.box();
            Vec3 motion = flight.velocity().add(input);
            if (box.minY < level.getMinY() || !loaded(box.expandTowards(motion))) {
                return new Step(flight, null, true);
            }
            Vec3 delta = Entity.collideBoundingBox(body, motion, box, level, List.of());
            AABB moved = box.move(delta);
            boolean floor = delta.y > motion.y + EPSILON;
            // Same-tick impact only counts as safe if the engine's resetting ray reached water before impact.
            BlockPos water = floor ? waterBeforeImpact(flight.feet(), delta) : waterIn(moved);
            double vx = Math.abs(delta.x - motion.x) <= EPSILON ? motion.x * AIR_DRAG : 0;
            double vz = Math.abs(delta.z - motion.z) <= EPSILON ? motion.z * AIR_DRAG : 0;
            Flight next = new Flight(moved, new Vec3(vx, (motion.y - gravity) * VERTICAL_DRAG, vz));
            return new Step(next, water, floor || water != null);
        }

        private BlockPos waterBeforeImpact(Vec3 feet, Vec3 movement) {
            double length = movement.length();
            if (length < 1) {
                return null;
            }
            Vec3 end = feet.add(movement.scale(Math.min(8, length) / length));
            BlockHitResult hit = level.clip(new ClipContext(feet, end, ClipContext.Block.FALLDAMAGE_RESETTING,
                    ClipContext.Fluid.WATER, body));
            return hit.getType() == HitResult.Type.BLOCK && fluid(hit.getBlockPos()).is(FluidTags.WATER)
                    ? hit.getBlockPos() : null;
        }

        private BlockPos waterIn(AABB moved) {
            AABB box = moved.deflate(0.001);
            BlockPos nearest = null;
            double distance = Double.POSITIVE_INFINITY;
            Vec3 center = box.getCenter();
            for (BlockPos cell : BlockPos.betweenClosed(Mth.floor(box.minX), Mth.floor(box.minY), Mth.floor(box.minZ),
                    Mth.floor(box.maxX), Mth.floor(box.maxY), Mth.floor(box.maxZ))) {
                FluidState state = fluid(cell);
                if (state.is(FluidTags.WATER) && cell.getY() + state.getHeight(level, cell) > box.minY) {
                    double offset = Vec3.atCenterOf(cell).distanceToSqr(center.x, box.minY, center.z);
                    if (offset < distance) {
                        distance = offset;
                        nearest = cell.immutable();
                    }
                }
            }
            return nearest;
        }

        private boolean loaded(AABB box) {
            for (int x = Mth.floor(box.minX) >> 4; x <= Mth.floor(box.maxX) >> 4; x++) {
                for (int z = Mth.floor(box.minZ) >> 4; z <= Mth.floor(box.maxZ) >> 4; z++) {
                    if (chunk(x, z) == null) {
                        return false;
                    }
                }
            }
            return true;
        }

        private FluidState fluid(BlockPos pos) {
            ChunkAccess chunk = chunk(pos.getX() >> 4, pos.getZ() >> 4);
            return chunk == null ? Fluids.EMPTY.defaultFluidState() : chunk.getFluidState(pos);
        }

        private ChunkAccess chunk(int x, int z) {
            long key = ChunkPos.asLong(x, z);
            if (!chunks.containsKey(key)) {
                chunks.put(key, body.level().getChunkSource().getChunkNow(x, z));
            }
            return chunks.get(key);
        }

        private static double coastFactor(int ticks) {
            return (1 - Math.pow(AIR_DRAG, ticks)) / (1 - AIR_DRAG);
        }
    }
}
