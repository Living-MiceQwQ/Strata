package com.strata.navigation;

import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.entity.Controls;
import com.dwinovo.numen.api.entity.DigTime;
import com.dwinovo.numen.api.entity.Hotbar;
import com.dwinovo.numen.api.entity.Mouse;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.nav.CompanionPorts;
import com.dwinovo.numen.nav.Trip;
import com.dwinovo.numen.pathing.api.PlanQuery;
import com.dwinovo.numen.pathing.api.Planning;
import com.dwinovo.numen.pathing.api.Snapshots;
import com.dwinovo.numen.pathing.plan.Breath;
import com.dwinovo.numen.pathing.plan.Stance;
import com.dwinovo.numen.pathing.plan.Threats;
import com.dwinovo.numen.pathing.plan.WorldView;
import com.dwinovo.numen.pathing.search.Goal;
import com.dwinovo.numen.pathing.search.Route;
import com.dwinovo.numen.pathing.spec.RouteSpec;
import com.dwinovo.numen.pathing.world.Kinematics;
import com.dwinovo.numen.permission.Verdict;
import com.strata.StrataMod;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Finds and follows a collision-free swimming route while Numen's breath reflex owns the body. */
public final class BreathRescue {
    private static final int RADIUS = 16;
    private static final int SEARCH_BUDGET = 6_000;
    private static final int SEARCH_INTERVAL = 16;
    private static final int STALL_TICKS = 24;
    private static final int MAX_TRAIL = 96;
    private static final double ARRIVAL = 0.10;
    private static final double TURN_TOLERANCE = 0.015;
    private static final double EPSILON = 0.0001;
    private static final RouteSpec ESCAPE_SPEC = RouteSpec.defaults().edit().consent(false).build();

    private enum RouteKind { SURFACE, TRAIL, SEARCH }

    private final List<Vec3> trail = new ArrayList<>();
    private Level trailLevel;
    private BlockPos searchedFrom;
    private long searchedAt;
    private boolean capped;
    private boolean surfacing;
    private boolean trailStalled;
    private BlockPos stalledColumn;
    private RouteKind routeKind;
    private List<Vec3> route = List.of();
    private int next;
    private long progressedAt;
    private double closest = Double.POSITIVE_INFINITY;
    private BlockPos digging;
    private Planning alternate;
    private long searchAgainAt;
    private boolean reportedBlocked;

    public static BreathRescue of(NumenPlayer body) {
        return body.state(BreathRescue.class, BreathRescue::new);
    }

    public boolean canRun(NumenPlayer body, boolean nativeDecision) {
        boolean submerged = body.isEyeInFluid(FluidTags.WATER);
        observe(body, submerged);
        if (!submerged) {
            if (surfacing && body.getAirSupply() < body.getMaxAirSupply()) {
                return true;
            }
            if (surfacing) {
                report(body, "I reached air and caught my breath.");
            }
            resetRoute();
            return nativeDecision;
        }
        if (surfacing || nativeDecision) {
            return true;
        }
        Trip trip = Trip.current(body);
        if (trip != null && trip.plannedDive()) {
            return false;
        }
        checkNearbyAir(body, false);
        if (!capped) {
            return false;
        }
        Breath air = Snapshots.breath(body);
        double swim = route.isEmpty() ? 12 * 20 : 12 + length(body.position(), route) * Snapshots.swimTicksPerBlock(body) * 1.4;
        return !air.lasts(air.after(air.now(), true, swim));
    }

    public void tick(NumenPlayer body) {
        boolean wet = body.isEyeInFluid(FluidTags.WATER);
        body.controls().releaseAll();
        if (!wet) {
            cancelSearch();
            stopDigging(body);
            if (!body.onGround() || body.isInWater()) {
                body.controls().press(Controls.Key.JUMP);
            }
            return;
        }

        if (!surfacing) {
            checkNearbyAir(body, true);
            surfacing = true;
            logRoute(body);
        }
        if (followRoute(body)) {
            return;
        }
        checkNearbyAir(body, false);
        if (followRoute(body) || (digging != null && tryAirHole(body))) {
            return;
        }
        stopDigging(body);
        if (searchOtherAir(body) || tryAirHole(body)) {
            return;
        }
        if (!reportedBlocked) {
            report(body, "My search for a reachable air pocket failed.");
            reportedBlocked = true;
        }
    }

    private boolean followRoute(NumenPlayer body) {
        if (route.isEmpty()) {
            return false;
        }
        long now = body.level().getGameTime();
        Vec3 feet = body.position();
        // At an elbow, wait until the next leg is clear from the actual position.
        while (next + 1 < route.size() && closeTo(feet, route.get(next))
                && clear(body, feet, route.get(next + 1), null)) {
            next++;
            closest = Double.POSITIVE_INFINITY;
        }
        Vec3 target = route.get(next);
        double left = feet.distanceTo(target);
        if (left < closest - 0.025) {
            closest = left;
            progressedAt = now;
        }
        if (now - progressedAt < STALL_TICKS && clear(body, feet, target, null)) {
            stopDigging(body);
            steer(body, feet, target, closeTo(feet, target) ? TURN_TOLERANCE : ARRIVAL);
            return true;
        }
        trailStalled |= routeKind == RouteKind.TRAIL;
        if (routeKind == RouteKind.SURFACE) {
            stalledColumn = body.blockPosition();
        }
        setRoute(body, List.of(), null);
        searchedFrom = null;
        return false;
    }

    public void stop(NumenPlayer body, Task.StopReason reason) {
        stopDigging(body);
        cancelSearch();
        searchedFrom = null;
        if (reason == Task.StopReason.BODY_GONE) {
            trail.clear();
            resetRoute();
        }
    }

    private void resetRoute() {
        cancelSearch();
        surfacing = false;
        capped = false;
        trailStalled = false;
        stalledColumn = null;
        searchedFrom = null;
        searchAgainAt = 0;
        reportedBlocked = false;
        routeKind = null;
        route = List.of();
        next = 0;
    }

    private void observe(NumenPlayer body, boolean submerged) {
        Vec3 feet = body.position();
        if (trailLevel != body.level()) {
            trailLevel = body.level();
            trail.clear();
            resetRoute();
        }
        if (!submerged) {
            if (breathable(body, feet)) {
                trail.clear();
                trail.add(feet);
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

    private void checkNearbyAir(NumenPlayer body, boolean force) {
        if (!force && alternate != null) {
            return;
        }
        BlockPos eye = BlockPos.containing(body.getEyePosition());
        long now = body.level().getGameTime();
        if (!force && eye.equals(searchedFrom) && now - searchedAt < SEARCH_INTERVAL) {
            return;
        }
        searchedFrom = eye;
        searchedAt = now;
        Vec3 above = surfaceAbove(body, eye);
        capped = above == null;
        if (!capped && (stalledColumn == null || stalledColumn.getX() != eye.getX() || stalledColumn.getZ() != eye.getZ())) {
            setRoute(body, List.of(above), RouteKind.SURFACE);
        } else if (!trailStalled) {
            setRoute(body, backtrack(body), RouteKind.TRAIL);
        }
        if (surfacing && !route.isEmpty()) {
            logRoute(body);
        }
    }

    private void setRoute(NumenPlayer body, List<Vec3> path, RouteKind kind) {
        route = path;
        routeKind = kind;
        next = 0;
        progressedAt = body.level().getGameTime();
        closest = Double.POSITIVE_INFINITY;
    }

    private static Vec3 surfaceAbove(NumenPlayer body, BlockPos eye) {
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

    private boolean searchOtherAir(NumenPlayer body) {
        long now = body.level().getGameTime();
        if (alternate == null) {
            if (now < searchAgainAt) {
                return false;
            }
            var goal = new AirPocket(body.blockPosition(), body.getEyeHeight());
            alternate = CompanionPorts.navigator(body, Threats.NONE, List.of())
                    .plan(new PlanQuery(goal, ESCAPE_SPEC, SEARCH_BUDGET));
        }
        var result = alternate.poll();
        if (result == null) {
            return true;
        }
        alternate = null;
        searchAgainAt = now + SEARCH_INTERVAL;
        Route found = result.route();
        if (found == null || found.legs().isEmpty()) {
            return false;
        }
        List<Vec3> waypoints = found.legs().stream().map(leg -> {
            var move = leg.maneuver();
            return new Vec3(move.to().getX() + 0.5, move.landing().feetY(), move.to().getZ() + 0.5);
        }).toList();
        List<Vec3> path = checkedRoute(body, waypoints);
        if (path.isEmpty() || !breathable(body, path.getLast())) {
            return false;
        }
        setRoute(body, path, RouteKind.SEARCH);
        logRoute(body);
        return followRoute(body);
    }

    private List<Vec3> backtrack(NumenPlayer body) {
        if (trail.isEmpty() || !breathable(body, trail.getFirst())) {
            return List.of();
        }
        return checkedRoute(body, trail.reversed());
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

    private void logRoute(NumenPlayer body) {
        if (!route.isEmpty()) {
            StrataMod.LOG.info("[strata-breath] {} seeking air via {} ({} waypoints)",
                    body.getScoreboardName(), routeKind, route.size());
        }
    }

    private void cancelSearch() {
        if (alternate != null) {
            alternate.cancel();
            alternate = null;
        }
    }

    private record AirPocket(BlockPos origin, double eyeHeight) implements Goal {
        @Override
        public boolean contains(int x, int y, int z, Stance stance) {
            return stance != null && Math.abs(x - origin.getX()) <= RADIUS && Math.abs(y - origin.getY()) <= RADIUS
                    && Math.abs(z - origin.getZ()) <= RADIUS;
        }

        @Override
        public double arrival(WorldView world, int x, int y, int z, Stance stance) {
            Vec3 eye = new Vec3(x + 0.5, stance.feetY() + eyeHeight - ARRIVAL, z + 0.5);
            return breathable(world, eye) ? 0 : Double.POSITIVE_INFINITY;
        }

        @Override public double estimate(int x, int y, int z, Kinematics.Pace pace) { return 0; }
        @Override public LongSet endCells() { return null; }
        @Override public Heights heights() { return null; }
        @Override public Anchor anchor(Vec3 from) { return null; }
    }

    private static boolean breathable(NumenPlayer body, Vec3 feet) {
        // Require a little room above the surface so a small overshoot cannot end the breath early.
        Vec3 eye = feet.add(0, body.getEyeHeight() - ARRIVAL, 0);
        BlockPos pos = BlockPos.containing(eye);
        if (!loaded(body.level(), pos)) {
            return false;
        }
        return breathable(body.level(), eye);
    }

    private static boolean breathable(BlockGetter level, Vec3 eye) {
        BlockPos pos = BlockPos.containing(eye);
        FluidState fluid = level.getFluidState(pos);
        return fluid.isEmpty() || fluid.is(FluidTags.WATER) && eye.y >= pos.getY() + fluid.getHeight(level, pos);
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

    private static void steer(NumenPlayer body, Vec3 from, Vec3 target, double tolerance) {
        Vec3 error = target.subtract(from);
        if (error.horizontalDistance() > tolerance) {
            body.look().faceToward(target.x, target.z);
            body.controls().press(Controls.Key.FORWARD);
        }
        body.controls().set(Controls.Key.JUMP, error.y > tolerance);
        body.controls().set(Controls.Key.SNEAK, error.y < -tolerance);
    }

    private boolean tryAirHole(NumenPlayer body) {
        Level level = body.level();
        BlockPos roof = BlockPos.containing(body.getEyePosition()).above();
        while (roof.getY() - body.getEyeY() <= body.blockInteractionRange()
                && level.getFluidState(roof).is(FluidTags.WATER)) {
            roof = roof.above();
        }
        if (roof.getY() - body.getEyeY() > body.blockInteractionRange()) {
            return false;
        }
        BlockState state = level.getBlockState(roof);
        if (state.getCollisionShape(level, roof).isEmpty() || !state.getFluidState().isEmpty()
                || !level.getFluidState(roof.above()).isEmpty() || state.getDestroySpeed(level, roof) < 0) {
            return false;
        }
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (!level.getFluidState(roof.relative(side)).isEmpty()) {
                return false;
            }
        }
        Vec3 feet = body.position();
        Vec3 exposed = new Vec3(feet.x, roof.getY() + 0.2 - body.getEyeHeight(), feet.z);
        if (!clear(body, feet, exposed, roof)
                || UnstableEdits.releasesGravityBlock(level, roof, Blocks.AIR.defaultBlockState())
                || UnstableEdits.bearsStalactite(level, roof)
                || Permission.judge(body, Action.breakBlock(roof, state)).kind() != Verdict.Kind.ALLOW) {
            return false;
        }
        if (!roof.equals(digging)) {
            int riseTicks = Mth.ceil(Math.max(0, exposed.y - feet.y) * Snapshots.swimTicksPerBlock(body));
            int available = (int) Math.min(12 * 20, Snapshots.breath(body).now().left()) - 16 - riseTicks;
            if (available < 1 || !equipForHole(body, state, available)) {
                return false;
            }
        }
        body.look().at(Vec3.atCenterOf(roof));
        if (body.mouse().on(roof) == null) {
            return false;
        }
        digging = roof;
        Mouse.Strike strike = body.mouse().dig();
        if (strike instanceof Mouse.Strike.Refused || strike instanceof Mouse.Strike.Missed) {
            stopDigging(body);
            return false;
        }
        if (level.getBlockState(roof) != state) {
            stalledColumn = null;
            searchedFrom = null;
        }
        return true;
    }

    private static boolean equipForHole(NumenPlayer body, BlockState state, int available) {
        DigTime.Mining mining = DigTime.Mining.of(body);
        int best = DigTime.ticks(mining, body.isCreative(), body.getMainHandItem(), state, true, body.onGround());
        int slot = body.getInventory().getSelectedSlot();
        var items = body.getInventory().getNonEquipmentItems();
        for (int i = 0; i < items.size(); i++) {
            int cost = DigTime.ticks(mining, body.isCreative(), items.get(i), state, true, body.onGround());
            if (cost < best) {
                best = cost;
                slot = i;
            }
        }
        ItemStack offhand = body.getOffhandItem();
        int offhandCost = DigTime.ticks(mining, body.isCreative(), offhand, state, true, body.onGround());
        if (offhandCost < best) {
            best = offhandCost;
            slot = Hotbar.OFFHAND;
        }
        if (best > available) {
            return false;
        }
        body.hotbar().hold(slot);
        return true;
    }

    private void stopDigging(NumenPlayer body) {
        if (digging != null) {
            body.mouse().release();
            digging = null;
        }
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
