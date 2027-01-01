package com.strata.tactics;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ArrowArcTest {
    private static ArrowArc.Solution solve(java.util.function.IntFunction<Vec3> offset, Vec3 inherited,
                                            double speed, boolean high) {
        return ArrowArc.solve(offset, inherited, new com.dwinovo.numen.api.combat.Flight.Arc(
                speed,.05,.99,.5,true), high, ArrowArc.HORIZON);
    }

    @Test void flightParametersAndBudgetAreHonored() {
        var straight = new com.dwinovo.numen.api.combat.Flight.Arc(2,0,1,.1,false);
        var hit = ArrowArc.solve(i -> new Vec3(12,0,0),Vec3.ZERO,straight,false,80);
        assertEquals(6,hit.ticks(),.001);
        var bow = new com.dwinovo.numen.api.combat.Flight.Arc(3,.05,.99,.5,true);
        assertNull(ArrowArc.solve(i -> new Vec3(48,0,0),Vec3.ZERO,bow,true,80));
    }

    @Test void bothRootsReachTheTargetUnderDiscreteDragAndGravity() {
        Vec3 delta = new Vec3(48,0,0);
        var low = solve(i -> delta, Vec3.ZERO,3,false);
        var high = solve(i -> delta, Vec3.ZERO,3,true);
        assertTrue(low.ticks() < 20 && high.ticks() > 90);
        assertTrue(high.direction().y > low.direction().y);
        for (var solution : new ArrowArc.Solution[]{low,high}) {
            Vec3 v = solution.direction().scale(3), point = Vec3.ZERO;
            for (double left = solution.ticks(); left > 0; left--) {
                point = point.add(v.scale(Math.min(left,1)));
                v = v.scale(.99).add(0,-.05,0);
            }
            assertTrue(delta.distanceTo(point) < .001);
        }
        var partial = solve(i -> delta, Vec3.ZERO,2.24,false);
        assertTrue(partial.direction().y > low.direction().y);
        assertNull(solve(i -> delta, Vec3.ZERO,1,false));
    }

    @Test void lateralVelocityAndLandingAffectLead() {
        var arc = solve(i -> new Vec3(48, i < 12 ? i * .1 : 0, .2*i),
                new Vec3(0,0,.3),3,false);
        assertTrue(arc.direction().z < 0);
        assertTrue(arc.direction().y < .16);
    }
}
