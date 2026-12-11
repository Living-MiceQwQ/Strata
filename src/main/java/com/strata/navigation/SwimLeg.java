package com.strata.navigation;

import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.function.BiPredicate;

/** Keeps the clearance check and the waypoints used to steer through a turn in agreement. */
final class SwimLeg {
    private SwimLeg() {}

    static boolean append(List<Vec3> route, Vec3 from, Vec3 to, BiPredicate<Vec3, Vec3> clear) {
        if (clear.test(from, to)) {
            route.add(to);
            return true;
        }
        List<Vec3> turns = List.of(
                new Vec3(from.x, to.y, from.z),
                new Vec3(to.x, from.y, to.z),
                new Vec3(to.x, from.y, from.z),
                new Vec3(from.x, from.y, to.z),
                new Vec3(to.x, to.y, from.z),
                new Vec3(from.x, to.y, to.z));
        for (Vec3 turn : turns) {
            if (!turn.equals(from) && !turn.equals(to) && clear.test(from, turn) && clear.test(turn, to)) {
                route.add(turn);
                route.add(to);
                return true;
            }
        }
        return false;
    }
}
