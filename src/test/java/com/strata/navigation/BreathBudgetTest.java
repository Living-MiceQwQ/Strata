package com.strata.navigation;

import org.junit.jupiter.api.Test;

import static com.strata.navigation.BreathBudget.Strategy.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BreathBudgetTest {
    @Test
    void aSixSecondSwimStartsWithExactlyThirtyTicksToSpare() {
        assertFalse(new BreathBudget(151).mustSurface(120));
        assertTrue(new BreathBudget(150).mustSurface(120));
        assertTrue(new BreathBudget(100).mustSurface(Double.POSITIVE_INFINITY));
        assertFalse(new BreathBudget(Double.POSITIVE_INFINITY).mustSurface(Double.POSITIVE_INFINITY));
    }

    @Test
    void priorityWithinTheBudgetAndFastestPhysicalEscapeAfterItRunsOut() {
        var air = new BreathBudget(120);
        assertEquals(SWIM, air.choose(120, 12, 15, 16, 18));
        assertEquals(DOOR, air.choose(130, 100, 15, 16, 18));
        assertEquals(TRAIL, air.choose(130, 140, 110, 16, 18));
        assertEquals(DIG, air.choose(130, 140, 150, 116, 18));
        assertEquals(CRAFT, air.choose(130, 140, 150, 160, 118));
        assertEquals(TRAIL, air.choose(140, 150, 130, 160, 121));
        double no = Double.POSITIVE_INFINITY;
        assertNull(air.choose(no, no, no, no, 130));
    }

    @Test
    void aRecoveredDoorIsNotImmediatelyPlacedAgainUnderASealedCeiling() {
        double none = Double.POSITIVE_INFINITY;
        assertFalse(new BreathBudget(285).mustSurface(none, 8));
        assertTrue(new BreathBudget(38).mustSurface(none, 8));
        assertTrue(new BreathBudget(50).mustSurface(24, 8));
        assertTrue(new BreathBudget(220).mustSurface(none, none));
    }
}
