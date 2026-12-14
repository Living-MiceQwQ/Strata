package com.strata.navigation;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.pathing.api.Snapshots;
import com.dwinovo.numen.pathing.plan.BodySnapshot;
import com.dwinovo.numen.pathing.plan.Breath;
import com.dwinovo.numen.pathing.plan.CostModel;
import com.dwinovo.numen.pathing.plan.Permit;
import com.dwinovo.numen.pathing.plan.Stance;
import com.dwinovo.numen.pathing.plan.Threats;
import com.dwinovo.numen.pathing.plan.WorldView;
import com.dwinovo.numen.pathing.search.Favoring;
import com.dwinovo.numen.pathing.search.Goal;
import com.dwinovo.numen.pathing.search.Origin;
import com.dwinovo.numen.pathing.search.Pending;
import com.dwinovo.numen.pathing.search.Route;
import com.dwinovo.numen.pathing.search.Search;
import com.dwinovo.numen.pathing.search.SearchResult;
import com.dwinovo.numen.pathing.search.SearchView;
import com.dwinovo.numen.pathing.search.Searches;
import com.dwinovo.numen.pathing.search.WorldSnapshot;
import com.dwinovo.numen.pathing.spec.RouteSpec;
import com.dwinovo.numen.pathing.world.Kinematics;
import com.dwinovo.numen.pathing.world.Semantics;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

/** Time to the nearest reachable air, measured independently from the normal travel reserve. */
final class AirSearch {
    static final int INTERVAL = 10;
    private static final int EXPANSIONS = 12_000;
    private static final RouteSpec SWIM = RouteSpec.defaults().edit().allow(Semantics.Kind.FLOWING_WATER)
            .changes(false).consent(false).wadePenalty(0).jumpPenalty(0).exposurePenalty(0).build();

    private long refreshAt = Long.MIN_VALUE;
    private Pending<SearchResult> pending;
    private Route cached;
    private boolean checked;
    private double verticalTicks = Double.POSITIVE_INFINITY;
    private double routeTicks = Double.POSITIVE_INFINITY;

    void refresh(NumenPlayer body) {
        long now = body.level().getGameTime();
        if (pending != null) {
            SearchResult result = pending.poll();
            if (result != null) {
                pending = null;
                checked = true;
                cached = result.arrived() && result.route().edits().isEmpty() ? result.route() : null;
                routeTicks = cached == null ? Double.POSITIVE_INFINITY
                        : cached.legs().stream().mapToDouble(Route.Leg::ticks).sum();
            }
        }
        if (now < refreshAt) return;
        refreshAt = now + INTERVAL;
        if (pending != null) {
            pending.cancel();
            checked = true;
        }
        BodySnapshot snapshot = Snapshots.of(body).afoot();
        Vec3 above = BreathRescue.surfaceAbove(body, BlockPos.containing(body.getEyePosition()));
        verticalTicks = above == null ? Double.POSITIVE_INFINITY
                : above.distanceTo(body.position()) * Snapshots.swimTicksPerBlock(body);
        BlockPos start = Origin.of(body.level(), snapshot.stats(), body.getX(), body.getY(), body.getZ())
                .orElse(body.blockPosition());
        var world = WorldSnapshot.around(body.level(), start, 2);
        pending = Searches.submit(route(world, start, snapshot), Searches.Urgency.NOW);
    }

    boolean checked() {
        return checked;
    }

    double ticks() {
        return Math.min(verticalTicks, routeTicks);
    }

    Route cached() {
        return cached;
    }

    void clear() {
        if (pending != null) pending.cancel();
        pending = null;
        cached = null;
        checked = false;
        verticalTicks = Double.POSITIVE_INFINITY;
        routeTicks = Double.POSITIVE_INFINITY;
        refreshAt = Long.MIN_VALUE;
    }

    static Search route(SearchView world, BlockPos start, BodySnapshot body) {
        CostModel model = CostModel.of(SWIM, body, (change, pos, state, level) -> Permit.deny("swim only"),
                Optional::empty, Threats.NONE);
        return new Search(world, model, start, new AirPocket(body.stats().eyeHeight()), EXPANSIONS, Favoring.NONE)
                .breathing(Breath.UNLIMITED);
    }

    static boolean breathable(BlockGetter world, Vec3 eye) {
        BlockPos at = BlockPos.containing(eye);
        var fluid = world.getFluidState(at);
        return fluid.isEmpty() || fluid.is(FluidTags.WATER) && eye.y >= at.getY() + fluid.getHeight(world, at);
    }

    private record AirPocket(double eyeHeight) implements Goal {
        @Override
        public boolean contains(int x, int y, int z, Stance stance) {
            return stance != null;
        }

        @Override
        public double arrival(WorldView world, int x, int y, int z, Stance stance) {
            var eye = new Vec3(x + 0.5, stance.feetY() + eyeHeight - 0.1, z + 0.5);
            return breathable(world, eye) ? 0 : Double.POSITIVE_INFINITY;
        }

        // With no known destination, a zero lower bound settles possible air pockets in time order.
        @Override public double estimate(int x, int y, int z, Kinematics.Pace pace) { return 0; }
        @Override public LongSet endCells() { return null; }
        @Override public Heights heights() { return null; }
        @Override public Anchor anchor(Vec3 from) { return null; }
    }
}
