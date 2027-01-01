package com.strata.tactics;

import com.dwinovo.numen.api.combat.Flight;
import net.minecraft.world.phys.Vec3;
import java.util.function.IntFunction;

/** Invert the discrete arrow recurrence, including a fractional final segment. */
final class ArrowArc {
    static final int HORIZON = 128;
    private ArrowArc() {}

    record Solution(Vec3 direction, double ticks) {}

    static double factor(double ticks, double drag) {
        if (drag == 1) return ticks;
        int n = (int) ticks;
        double retained = Math.pow(drag, n);
        return (1 - retained) / (1 - drag) + (ticks - n) * retained;
    }

    private static Vec3 required(Vec3 delta, Vec3 inherited, double ticks, Flight.Arc flight) {
        double drag = flight.drag();
        double travel = factor(ticks, drag);
        int n = (int) ticks;
        double drop = flight.gravity() * (drag == 1 ? n * (ticks - (n + 1) * .5)
                : (ticks - travel) / (1 - drag));
        return delta.add(0, drop, 0).scale(1 / travel).subtract(inherited);
    }

    // The required launch speed first falls and then rises. Both crossings matter.
    static Solution solve(IntFunction<Vec3> offset, Vec3 inherited, Flight.Arc flight, boolean high, int limit) {
        double speed = flight.velocity();
        boolean above = true;
        for (int n = 1; n <= limit; n++) {
            Vec3 end = offset.apply(n);
            if (end == null) return null;
            boolean next = required(end, inherited, n, flight).lengthSqr() > speed * speed;
            if (above != next && high == next) {
                Vec3 start = offset.apply(n - 1);
                double lo = n - 1, hi = n;
                Vec3 aim = null;
                for (int k = 0; k < 16; k++) {
                    double mid = (lo + hi) / 2;
                    aim = required(start.lerp(end, mid - n + 1), inherited, mid, flight);
                    if ((aim.lengthSqr() > speed * speed) == above) lo = mid;
                    else hi = mid;
                }
                return new Solution(aim.normalize(), (lo + hi) / 2);
            }
            above = next;
        }
        return null;
    }
}
