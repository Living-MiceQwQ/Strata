package com.strata.navigation;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SwimLegTest {
    private static final AABB BODY = new AABB(-0.3, 0, -0.3, 0.3, 1.8, 0.3);

    @Test
    void turnsUnderTheLedgesFromBothDrowningCases() {
        assertDescendThenSwim(new Vec3(21.5, 7.549, -85.459), new Vec3(21.5, 7.028, -85.267),
                new AABB(21, 9, -85, 22, 10, -84));
        assertDescendThenSwim(new Vec3(28.5, 21.235, -86.424), new Vec3(28.5, 21, -85.934),
                new AABB(28, 23, -86, 29, 24, -85));
    }

    @Test
    void leavesTheRouteAloneWhenEveryOrderHitsARealObstruction() {
        Vec3 from = new Vec3(0.5, 2.1, 0.5);
        Vec3 to = new Vec3(1.5, 1.5, 0.5);
        List<Vec3> route = new ArrayList<>();

        assertFalse(SwimLeg.append(route, from, to, clearance(new AABB(1, 0, 0, 2, 5, 1))));
        assertTrue(route.isEmpty());
    }

    private static void assertDescendThenSwim(Vec3 from, Vec3 to, AABB ledge) {
        BiPredicate<Vec3, Vec3> clear = clearance(ledge);
        List<Vec3> route = new ArrayList<>();

        assertFalse(clear.test(from, to));
        assertTrue(SwimLeg.append(route, from, to, clear));
        assertEquals(List.of(new Vec3(from.x, to.y, from.z), to), route);
    }

    private static BiPredicate<Vec3, Vec3> clearance(AABB obstacle) {
        return (from, to) -> !BODY.move(from).expandTowards(to.subtract(from)).deflate(0.0001).intersects(obstacle);
    }
}
