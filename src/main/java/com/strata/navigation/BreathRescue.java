package com.strata.navigation;

import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.entity.Controls;
import com.dwinovo.numen.api.entity.Mouse;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.nav.Trip;
import com.dwinovo.numen.pathing.api.Snapshots;
import com.dwinovo.numen.pathing.search.Route;
import com.strata.StrataMod;
import com.strata.navigation.BreathBudget.Strategy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.block.InfestedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

/** The oxygen reflex owns movement and both hands until it reaches air and restores the supply. */
public final class BreathRescue {
    private static final int STALL_TICKS = 24;
    private static final int MAX_TRAIL = 128;
    private static final double ARRIVAL = 0.10;
    private static final double TURN_TOLERANCE = 0.015;
    private static final double EPSILON = 0.0001;
    private static final double NONE = Double.POSITIVE_INFINITY;

    private record Path(List<Vec3> steps, double ticks) {}
    private record DoorPlan(BlockPos lower, Path path, DoorCraft craft) {
        double ticks() {
            return path.ticks() + 6 + (craft == null ? 0 : craft.ticks());
        }
    }
    private record Hole(BlockPos roof, BlockState state, Vec3 air, DoorSupport.Tool tool, double ticks) {}

    private final AirSearch search = new AirSearch();
    private final List<Vec3> trail = new ArrayList<>();
    private final EnumSet<Strategy> failed = EnumSet.noneOf(Strategy.class);
    private Level trailLevel;
    private double trailEye;
    private boolean surfacing;
    private boolean reportedBlocked;
    private boolean recovering;
    private Strategy action;
    private List<Vec3> route = List.of();
    private int next;
    private long progressedAt;
    private double closest = NONE;
    private long retryAt;
    private long fallbackCheck;
    private double fallbackTicks = NONE;
    private Hole hole;
    private DoorPlan plan;
    private DoorSupport door;
    private int workTicks;

    public static BreathRescue of(NumenPlayer body) {
        return body.state(BreathRescue.class, BreathRescue::new);
    }

    public boolean canRun(NumenPlayer body) {
        boolean submerged = body.isEyeInFluid(FluidTags.WATER);
        observe(body, submerged);
        if (recovering) return true;
        if (!submerged) {
            search.clear();
            if (!surfacing) return false;
            if (body.getAirSupply() < body.getMaxAirSupply()) return true;
            if (door != null && door.intact(body)) {
                recovering = true;
                return true;
            }
            DiveWork.of(body).surfaced();
            reset();
            return false;
        }
        if (!surfacing) {
            Trip trip = Trip.current(body);
            if ((PlannedWater.active(body) || (trip != null && trip.plannedDive()))
                    && budget(body).remaining() > SurvivalPolicy.DRIVER) {
                search.clear();
                return false;
            }
        }
        var budget = budget(body);
        if (!Double.isFinite(budget.remaining())) {
            reset();
            return false;
        }
        search.refresh(body);
        if (surfacing) return true;
        // Never stand idle on an asynchronous search when the time left is critical.
        if (!search.checked()) return budget.mustSurface(0);
        long now = body.level().getGameTime();
        if (search.ticks() == NONE && now >= fallbackCheck) {
            // No open air. A reusable shelter is itself a breathing route, not cause to keep
            // placing and breaking the same door on every return to full oxygen.
            fallbackTicks = alternativeTicks(body);
            fallbackCheck = now + AirSearch.INTERVAL;
        }
        return budget.mustSurface(search.ticks(), fallbackTicks);
    }

    private static BreathBudget budget(NumenPlayer body) {
        return new BreathBudget(Snapshots.breath(body).now().left());
    }

    public void tick(NumenPlayer body) {
        body.controls().releaseAll();
        if (recovering) {
            var result = door.recover(body);
            if (result == DoorSupport.Result.RUNNING) return;
            if (result == DoorSupport.Result.FAILED) report(body, "I caught my breath but could not recover my door.");
            reset();
            return;
        }
        if (!body.isEyeInFluid(FluidTags.WATER)) {
            if (hole != null) body.mouse().release();
            if (door == null && body.isInWater()) body.controls().press(Controls.Key.JUMP);
            return;
        }
        if (!surfacing) {
            surfacing = true;
            body.mouse().release();
        }
        if (action == null) {
            long now = body.level().getGameTime();
            if (now < retryAt) return;
            choose(body);
            if (action == null) {
                failed.clear();
                retryAt = now + AirSearch.INTERVAL;
                if (!reportedBlocked) {
                    StrataMod.LOG.warn("[strata-breath] blocked pos={} pose={} eye={} trailEye={} trail={} air={} search={}",
                            body.position(),body.getPose(),body.getEyeHeight(),trailEye,trail.size(),body.getAirSupply(),search.ticks());
                    report(body, "I cannot find a reachable air pocket or make one here.");
                    reportedBlocked = true;
                }
                return;
            }
            StrataMod.LOG.info("[strata-breath] {} {} air={} steps={}", body.getScoreboardName(), action,
                    body.getAirSupply(), route.size());
        }
        boolean running = switch (action) {
            case SWIM, TRAIL -> follow(body);
            case DOOR, CRAFT -> useDoor(body);
            case DIG -> openHole(body);
        };
        if (!running) {
            body.mouse().release();
            failed.add(action);
            clearAction();
        }
    }

    private void choose(NumenPlayer body) {
        BreathBudget budget = budget(body);
        Path swim = failed.contains(Strategy.SWIM) ? null : naturalRoute(body);
        double swimTicks = swim == null ? NONE : swim.ticks;
        if (swim != null && swimTicks <= budget.remaining()) {
            action = Strategy.SWIM;
            begin(body, swim.steps);
            return;
        }
        boolean carried = DoorSupport.hasDoor(body);
        if (carried && !failed.contains(Strategy.DOOR)) plan = doorPlan(body, false);
        Path back = failed.contains(Strategy.TRAIL) ? null : backtrack(body);
        hole = failed.contains(Strategy.DIG) ? null : airHole(body);
        double doorTicks = plan == null ? NONE : plan.ticks();
        double backTicks = back == null ? NONE : back.ticks;
        double digTicks = hole == null ? NONE : hole.ticks;
        if (!carried && !failed.contains(Strategy.CRAFT)
                && Math.min(backTicks, digTicks) > budget.remaining()) plan = doorPlan(body, true);

        action = budget.choose(swimTicks, doorTicks, backTicks, digTicks,
                plan == null || plan.craft == null ? NONE : plan.ticks());
        if (action == null) return;
        switch (action) {
            case SWIM -> begin(body, swim.steps);
            case TRAIL -> begin(body, back.steps);
            case DIG -> {
                body.hotbar().hold(hole.tool.slot());
                workTicks = hole.tool.ticks() + 16;
            }
            case DOOR, CRAFT -> {
                door = new DoorSupport(plan.lower);
                begin(body, plan.path.steps);
                workTicks = plan.craft == null ? 0 : plan.craft.ticks() + 8;
            }
        }
    }

    private double alternativeTicks(NumenPlayer body) {
        boolean carrying = DoorSupport.hasDoor(body);
        DoorPlan site = carrying ? doorPlan(body, false) : null;
        if (site != null) return site.ticks();
        Path back = backtrack(body);
        if (back != null) return back.ticks();
        Hole hole = airHole(body);
        if (hole != null) return hole.ticks();
        site = carrying ? null : doorPlan(body, true);
        return site == null ? NONE : site.ticks();
    }

    private static DoorPlan doorPlan(NumenPlayer body, boolean craft) {
        if (craft && DoorMaterials.plan(body.getInventory().getNonEquipmentItems(), true) == null) return null;
        double pace = Snapshots.swimTicksPerBlock(body);
        Vec3 from = body.position();
        int checked = 0;
        for (var at : BlockPos.withinManhattan(body.blockPosition(), 8, 16, 8)) {
            if (craft ? !DoorSupport.site(body, at) : !DoorSupport.canPlace(body, at)) continue;
            if (!body.level().getFluidState(at).is(FluidTags.WATER)) continue;
            Vec3 feet = Vec3.atBottomCenterOf(at);
            var path = checkedRoute(body, List.of(feet));
            if (path.isEmpty()) continue;
            DoorCraft work = craft ? DoorCraft.plan(body, at, feet) : null;
            if (craft && work == null) {
                if (++checked == 8) return null;
                continue;
            }
            return new DoorPlan(at.immutable(), new Path(path, length(from, path) * pace), work);
        }
        return null;
    }

    private boolean useDoor(NumenPlayer body) {
        if (door.intact(body)) {
            if (body.level().getGameTime() - progressedAt > STALL_TICKS) return false;
            steer(body, body.position(), DoorSupport.inside(body.level(), plan.lower), TURN_TOLERANCE);
            return true;
        }
        Vec3 feet = Vec3.atBottomCenterOf(plan.lower);
        if (!closeTo(body.position(), feet)) return follow(body);
        if (action == Strategy.CRAFT) {
            if (--workTicks < 0 || budget(body).remaining() < 1) return false;
            switch (plan.craft.tick(body)) {
                case RUNNING -> { return true; }
                case FAILED -> { return false; }
                case DONE -> action = Strategy.DOOR;
            }
        }
        var placed = door.place(body);
        if (placed == DoorSupport.Result.DONE) progressedAt = body.level().getGameTime();
        return placed != DoorSupport.Result.FAILED;
    }

    private void begin(NumenPlayer body, List<Vec3> path) {
        route = path;
        next = 0;
        closest = NONE;
        progressedAt = body.level().getGameTime();
    }

    private boolean follow(NumenPlayer body) {
        if (route.isEmpty()) return false;
        Vec3 from = body.position();
        while (next + 1 < route.size() && (closeTo(from, route.get(next))
                || clear(body, from, route.get(next + 1), null))) {
            next++;
            closest = NONE;
        }
        Vec3 target = route.get(next);
        long now = body.level().getGameTime();
        double left = target.distanceTo(from);
        if (left < closest - 0.025) {
            progressedAt = now;
            closest = left;
        }
        if (now - progressedAt >= STALL_TICKS || !clear(body, from, target, null)) return false;
        steer(body, from, target, closeTo(from, target) ? TURN_TOLERANCE : ARRIVAL);
        return true;
    }

    public void stop(NumenPlayer body, Task.StopReason reason) {
        if (hole != null || recovering) body.mouse().release();
        search.clear();
        if (reason == Task.StopReason.BODY_GONE) {
            trail.clear();
            reset();
        }
    }

    private void clearAction() {
        action = null;
        hole = null;
        plan = null;
        door = null;
        route = List.of();
    }

    private void reset() {
        clearAction();
        search.clear();
        failed.clear();
        surfacing = false;
        recovering = false;
        retryAt = 0;
        fallbackCheck = 0;
        fallbackTicks = NONE;
        reportedBlocked = false;
    }

    private void observe(NumenPlayer body, boolean submerged) {
        Vec3 feet = body.position();
        if (trailLevel != body.level()) {
            trailLevel = body.level();
            trail.clear();
            reset();
        }
        if (!submerged) {
            if (breathable(body, feet)) {
                trail.clear();
                trail.add(feet);
                trailEye = body.getEyeHeight();
            }
            return;
        }
        if (!surfacing && !trail.isEmpty()) {
            double moved = trail.getLast().distanceToSqr(feet);
            if (trail.size() >= MAX_TRAIL || moved > 9) {
                trail.clear();
            } else if (moved >= 0.25) {
                trail.add(feet);
            }
        }
    }

    private Path naturalRoute(NumenPlayer body) {
        Vec3 feet = body.position();
        double pace = Snapshots.swimTicksPerBlock(body);
        Vec3 above = surfaceAbove(body, BlockPos.containing(body.getEyePosition()));
        Path direct = above == null ? null : new Path(List.of(above), feet.distanceTo(above) * pace);
        Route cached = search.cached();
        if (direct == null && body.getEyeHeight() < 1) direct = lowExit(body, feet, pace);
        if (cached == null) return direct;
        List<Vec3> waypoints = cached.legs().stream().map(leg -> {
            var move = leg.maneuver();
            return new Vec3(move.to().getX() + 0.5, move.landing().feetY(), move.to().getZ() + 0.5);
        }).toList();
        if (waypoints.isEmpty()) waypoints = List.of(Vec3.atBottomCenterOf(cached.end()));
        List<Vec3> checked = checkedRoute(body, waypoints);
        if (checked.isEmpty() || !breathable(body, checked.getLast())) return direct;
        double ticks = cached.legs().stream().mapToDouble(Route.Leg::ticks).sum();
        if (direct != null && ticks >= direct.ticks) return direct;
        return new Path(checked, ticks);
    }

    // Slide clear of a one-block roof before rising. The direct diagonal clips its lip.
    private static Path lowExit(NumenPlayer body, Vec3 feet, double pace) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            var column = BlockPos.containing(feet).relative(side);
            Vec3 exit = new Vec3(column.getX()+.5, feet.y, column.getZ()+.5);
            if (!loaded(body.level(), column) || !clear(body, feet, exit, null)) continue;
            for (int up=1;up<=4;up++) {
                Vec3 air = exit.add(0, up, 0);
                if (!clear(body, exit, air, null)) break;
                if (breathable(body, air))
                    return new Path(List.of(exit, air), (feet.distanceTo(exit)+up)*pace);
            }
        }
        return null;
    }

    private Path backtrack(NumenPlayer body) {
        if (trail.isEmpty()) return null;
        var points = new ArrayList<>(trail.reversed());
        if (!breathable(body, trail.getFirst())) {
            Vec3 rise = trail.getFirst().add(0, Math.max(0, trailEye-body.getEyeHeight()), 0);
            if (!breathable(body, rise)) return null;
            points.add(rise);
        }
        List<Vec3> path = checkedRoute(body, points);
        return path.isEmpty() ? null : new Path(path, length(body.position(), path) * Snapshots.swimTicksPerBlock(body));
    }

    static Vec3 surfaceAbove(NumenPlayer body, BlockPos eye) {
        Level level = body.level();
        Vec3 feet = body.position();
        BlockPos.MutableBlockPos cell = eye.mutable();
        for (int y = eye.getY() + 1; y <= level.getMaxY() + 1; y++) {
            cell.setY(y);
            FluidState fluid = level.getFluidState(cell);
            if (!fluid.is(FluidTags.WATER)) {
                Vec3 target = new Vec3(feet.x, y + 0.15 - body.getEyeHeight(), feet.z);
                return fluid.isEmpty() && clear(body, feet, target, null) ? target : null;
            }
        }
        return null;
    }

    private static List<Vec3> checkedRoute(NumenPlayer body, List<Vec3> waypoints) {
        List<Vec3> path = new ArrayList<>(waypoints.size());
        Vec3 from = body.position();
        for (Vec3 step : waypoints) {
            if (!SwimLeg.append(path, from, step, (start, end) -> clear(body, start, end, null))) {
                return List.of();
            }
            from = step;
        }
        return path;
    }

    private static void report(NumenPlayer body, String message) {
        NumenEvents.emit(body, EventTypes.REFLEX, Map.of("reflex", "breath"), message, false);
    }

    private static boolean breathable(NumenPlayer body, Vec3 feet) {
        // Require a little room above the surface so a small overshoot cannot end the breath early.
        Vec3 eye = feet.add(0, body.getEyeHeight() - ARRIVAL, 0);
        BlockPos pos = BlockPos.containing(eye);
        if (!loaded(body.level(), pos)) {
            return false;
        }
        return AirSearch.breathable(body.level(), eye);
    }

    private static boolean clear(NumenPlayer body, Vec3 from, Vec3 to, BlockPos removed) {
        AABB swept = body.getBoundingBox().move(from.subtract(body.position())).expandTowards(to.subtract(from)).deflate(EPSILON);
        Level level = body.level();
        int lastChunkX = Mth.floor(swept.maxX) >> 4;
        int lastChunkZ = Mth.floor(swept.maxZ) >> 4;
        for (int chunkX = Mth.floor(swept.minX) >> 4; chunkX <= lastChunkX; chunkX++) {
            for (int chunkZ = Mth.floor(swept.minZ) >> 4; chunkZ <= lastChunkZ; chunkZ++) {
                if (!level.getChunkSource().hasChunk(chunkX, chunkZ)) {
                    return false;
                }
            }
        }
        if (removed == null) {
            return !level.getBlockCollisions(body, swept).iterator().hasNext();
        }
        // For a prospective air hole, test the same swept box with just that block removed.
        for (BlockPos pos : BlockPos.betweenClosed(Mth.floor(swept.minX), Mth.floor(swept.minY) - 1, Mth.floor(swept.minZ),
                Mth.floor(swept.maxX), Mth.floor(swept.maxY), Mth.floor(swept.maxZ))) {
            if (pos.equals(removed)) {
                continue;
            }
            if (!loaded(level, pos) || level.getBlockState(pos).getCollisionShape(level, pos).toAabbs().stream()
                    .anyMatch(shape -> shape.move(pos).intersects(swept))) {
                return false;
            }
        }
        return true;
    }

    private static boolean loaded(Level level, BlockPos pos) {
        return level.getChunkSource().hasChunk(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static boolean closeTo(Vec3 from, Vec3 to) {
        return Math.abs(from.y - to.y) <= ARRIVAL && to.subtract(from).horizontalDistance() <= ARRIVAL;
    }

    static void steer(NumenPlayer body, Vec3 from, Vec3 target, double tolerance) {
        Vec3 error = target.subtract(from);
        if (error.horizontalDistance() > tolerance) {
            body.look().faceToward(target.x, target.z);
            body.controls().press(Controls.Key.FORWARD);
        }
        body.controls().set(Controls.Key.JUMP, error.y > tolerance);
        body.controls().set(Controls.Key.SNEAK, error.y < -tolerance);
    }

    private static Hole airHole(NumenPlayer body) {
        Level level = body.level();
        BlockPos roof = BlockPos.containing(body.getEyePosition()).above();
        while (roof.getY() - body.getEyeY() <= body.blockInteractionRange()
                && level.getFluidState(roof).is(FluidTags.WATER)) {
            roof = roof.above();
        }
        if (roof.getY() - body.getEyeY() > body.blockInteractionRange()) return null;
        BlockState state = level.getBlockState(roof);
        if (state.getCollisionShape(level, roof).isEmpty() || !state.getFluidState().isEmpty()
                || !level.getFluidState(roof.above()).isEmpty() || state.getDestroySpeed(level, roof) < 0
                || state.getBlock() instanceof IceBlock || state.getBlock() instanceof InfestedBlock) return null;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            var neighbor = roof.relative(side);
            if (!loaded(level, neighbor) || !level.getFluidState(neighbor).isEmpty()) return null;
        }
        Vec3 feet = body.position();
        Vec3 exposed = new Vec3(feet.x, roof.getY() + 0.25 - body.getEyeHeight(), feet.z);
        if (!clear(body, feet, exposed, roof)
                || UnstableEdits.releasesGravityBlock(level, roof, Blocks.AIR.defaultBlockState())
                || UnstableEdits.bearsStalactite(level, roof)
                || !Permission.judge(body, Action.breakBlock(roof, state)).allowed()) return null;
        var tool = DoorSupport.bestTool(body, state);
        if (tool.ticks() == Integer.MAX_VALUE) return null;
        double rise = Math.max(0, exposed.y - feet.y) * Snapshots.swimTicksPerBlock(body);
        return new Hole(roof, state, exposed, tool, tool.ticks() + rise + 2);
    }

    private boolean openHole(NumenPlayer body) {
        if (!route.isEmpty()) return follow(body);
        var state = body.level().getBlockState(hole.roof);
        if (state != hole.state) {
            body.mouse().release();
            if (!state.isAir()) return false;
            if (route.isEmpty()) begin(body, List.of(hole.air));
            return follow(body);
        }
        if (--workTicks < 0) return false;
        // Leaving the floor multiplies the underwater break time by five.
        body.controls().set(Controls.Key.JUMP, false);
        body.look().at(Vec3.atCenterOf(hole.roof));
        if (body.mouse().on(hole.roof) == null) return false;
        Mouse.Strike strike = body.mouse().dig();
        return !(strike instanceof Mouse.Strike.Refused || strike instanceof Mouse.Strike.Missed);
    }

    private static double length(Vec3 from, List<Vec3> route) {
        double result = 0;
        for (Vec3 step : route) {
            result += step.distanceTo(from);
            from = step;
        }
        return result;
    }
}
