package com.strata.tactics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RangedTacticsTest {
    @Test
    void extendedBowRangeCoversHighPillars() {
        assertTrue(RangedTactics.MAX_BOW_RANGE >= 64.0);
        assertEquals(20, RangedTactics.requiredBowDrawTicks(40.0));
        assertEquals(15, RangedTactics.requiredBowDrawTicks(18.0));
    }

    @Test
    void shootNowWhenApproachingRequiresPillaringOrLongWalk() {
        // High target at 44 blocks where approaching costs 20 block edits (pillaring).
        assertTrue(RangedTactics.shouldShootNow(44.0, 1.0, 120.0, 20, 12.0));
        // Close flat target where walking 4 blocks with 0 edits is tiny and improves hit rate dramatically.
        assertFalse(RangedTactics.shouldShootNow(60.0, 0.35, 10.0, 0, 10.0));
    }

    @Test
    void hitProbabilityDecreasesSmoothlyWithDistanceAndStaysPositive() {
        double near = RangedTactics.hitProbability(12.0, 0.6);
        double mid = RangedTactics.hitProbability(36.0, 0.6);
        double far = RangedTactics.hitProbability(70.0, 0.6);
        assertTrue(near > mid);
        assertTrue(mid > far);
        assertTrue(far >= 0.12);
    }
}
