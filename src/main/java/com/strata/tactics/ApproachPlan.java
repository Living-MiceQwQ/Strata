package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.nav.*;
import com.dwinovo.numen.pathing.api.*;
import com.dwinovo.numen.pathing.search.Goal;
import com.dwinovo.numen.pathing.search.Route;
import com.dwinovo.numen.pathing.spec.RouteSpec;
import net.minecraft.core.BlockPos;

/** A bounded read-only search. Vex keeps the body until the order accepts the handoff. */
final class ApproachPlan {
    private final BlockPos origin;
    private final long deadline;
    private Planning pending;
    private PlanResult result;

    ApproachPlan(NumenPlayer body, Goal goal, RouteSpec spec, long now) {
        origin = Feet.cell(body);
        deadline = now + 60;
        pending = CompanionPorts.navigator(body, CompanionPorts.dangers(body), ThrowawayBlocks.factory())
                .plan(PlanQuery.of(goal,spec));
    }

    void poll(long now) {
        if (pending == null) return;
        result = pending.poll();
        if (result != null) pending = null;
        else if (now >= deadline) cancel();
    }

    boolean pending() { return pending != null; }

    void cancel() {
        if (pending != null) pending.cancel();
        pending = null;
    }

    record Estimate(Route seed, double ticks, boolean impossible) {
        static final Estimate NONE = new Estimate(null,0,false);
    }

    Estimate estimate(NumenPlayer body, long now) {
        if (result == null || now > deadline) return Estimate.NONE;
        Route seed = result.route() != null ? result.route() : result.partial();
        if (seed != null && seed.legs().isEmpty()) seed = null;
        // Trip.prepared validates the seed. Costs and negative evidence belong to the old origin.
        boolean same = origin.equals(Feet.cell(body));
        double ticks = same && seed != null ? seed.legs().stream().mapToDouble(Route.Leg::ticks).sum() : 0;
        return new Estimate(seed,ticks,same && seed == null && result.outcome() instanceof Outcome.NoRoute);
    }
}
