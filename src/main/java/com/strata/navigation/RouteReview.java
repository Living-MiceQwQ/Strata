package com.strata.navigation;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.pickup.PickupDecisions;
import com.strata.pickup.PickupGoal;
import com.dwinovo.numen.pathing.drive.Trip;

public final class RouteReview {
    private static final ThreadLocal<RouteReview> ACTIVE = new ThreadLocal<>();
    private final NumenPlayer body;
    public String refusal;

    public RouteReview(NumenPlayer body) { this.body = body; }

    public <T> T during(java.util.function.Supplier<T> tick) {
        var previous = ACTIVE.get();
        ACTIVE.set(this);
        try { return tick.get(); }
        finally { if (previous == null) ACTIVE.remove(); else ACTIVE.set(previous); }
    }

    public static boolean holdPickup(PickupGoal goal, Trip trip) {
        var review = ACTIVE.get();
        if (review == null) return false;
        var course = trip.course();
        if (course.finished()) return false;
        var decisions = PickupDecisions.of(review.body);
        if (decisions.approved(goal.id()) || PickupDecisions.isRequestedDrop(review.body, goal.id())) return false;
        if (review.body.level().getEntity(goal.id()) instanceof net.minecraft.world.entity.projectile.arrow.AbstractArrow arrow
                && arrow.isAlive()
                && arrow.pickup == net.minecraft.world.entity.projectile.arrow.AbstractArrow.Pickup.ALLOWED) {
            return false;
        }
        double ticks = 0;
        for (int i = course.cur(); i < course.size(); i++) ticks += course.leg(i).ticks();
        // Request the normal Numen continuation *before* starting a short partial course.
        // This keeps one planner, including its edits, breathing state and search budget.
        if (!course.complete() && !PickupDecisions.expensive(ticks)) {
            trip.continueAhead();
            if (trip.searching()) return true;
        }
        review.refusal = decisions.check(review.body, goal.id(), ticks, course.complete());
        return review.refusal != null;
    }
}
