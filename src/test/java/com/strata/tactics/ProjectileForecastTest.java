package com.strata.tactics;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static com.strata.tactics.ProjectileForecast.impactFraction;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProjectileForecastTest {
    @Test
    void severeAtTwoThirdsIncludingAbsorption() {
        assertTrue(ProjectileDefenseChain.severe(8, 12));
        assertTrue(ProjectileDefenseChain.severe(8.1, 12));
        assertFalse(ProjectileDefenseChain.severe(7.99, 12));
        assertFalse(ProjectileDefenseChain.severe(8, 12 + 2));
    }

    private static final AABB BODY = new AABB(-0.3, 0, -0.3, 0.3, 1.8, 0.3);

    @Test
    void detectsArrowsThatOnlyClipTheEdgeOfTheBody() {
        var segment = shot(0.29, Double.POSITIVE_INFINITY);

        assertEquals(0.425, impactFraction(segment, BODY, BODY), 1.0E-9);
        assertFalse(Double.isFinite(impactFraction(shot(0.31, Double.POSITIVE_INFINITY), BODY, BODY)));
    }

    @Test
    void ignoresImpactsBehindCoverButKeepsHitsInFrontOfIt() {
        assertFalse(Double.isFinite(impactFraction(shot(0, 0.3), BODY, BODY)));
        assertTrue(Double.isFinite(impactFraction(shot(0, 0.6), BODY, BODY)));
    }

    @Test
    void considersTheMotionThatWouldCarryTheBodyOutOfAnArrowsPath() {
        var segment = shot(0, Double.POSITIVE_INFINITY);

        assertTrue(Double.isFinite(impactFraction(segment, BODY, BODY)));
        assertFalse(Double.isFinite(impactFraction(segment, BODY, BODY.move(0, 0, 1))));
        assertTrue(Double.isFinite(impactFraction(segment, BODY.move(0, 0, 0.6), BODY)));
    }

    @Test
    void recognizesAnIncomingArrowAlreadyInsideTheCollisionMarginButNotADeflectionLeavingTheBody() {
        var arriving = new ProjectileForecast.Segment(1, new Vec3(-0.35, 1.6, 0), new Vec3(1, 1.6, 0),
                Double.POSITIVE_INFINITY, 0.1, 1.35);
        var deflected = new ProjectileForecast.Segment(1, new Vec3(-0.25, 1.6, 0), new Vec3(-1, 1.6, 0),
                Double.POSITIVE_INFINITY, 0.1, 0.75);

        assertTrue(Double.isFinite(impactFraction(arriving, BODY, BODY)));
        assertFalse(Double.isFinite(impactFraction(deflected, BODY, BODY)));
    }

    @Test
    void prefersSurvivalOverTheLowerCostOfContinuing() {
        var lethal = new ProjectileDefenseChain.Risk(5, 0);
        var survives = new ProjectileDefenseChain.Risk(4, 3);

        assertTrue(survives.betterThan(lethal, 5));
        assertFalse(lethal.betterThan(survives, 5));
        assertFalse(survives.betterThan(lethal, 20));
    }

    @Test
    void rejectsImpactsBeforeTheShieldCanActivate() {
        assertFalse(ShieldGuard.canBlockInTime(4, 5));
        assertFalse(ShieldGuard.canBlockInTime(5, 5));
        assertTrue(ShieldGuard.canBlockInTime(6, 5));
        assertTrue(ShieldGuard.canBlockInTime(1, 0));
    }

    private static ProjectileForecast.Segment shot(double z, double obstruction) {
        return new ProjectileForecast.Segment(4, new Vec3(-2, 1.6, z), new Vec3(2, 1.6, z), obstruction, 0, 4);
    }
}
