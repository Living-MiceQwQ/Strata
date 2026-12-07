package com.strata.tactics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AutomaticThreatsTest {
    @Test
    void anObstructedTargetTimesOutWithoutApproachOrNewDamage() {
        AutomaticThreats.Obstruction threat = new AutomaticThreats.Obstruction(100, 4, 90);

        assertTrue(threat.observe(128, 4.2, 90));
        assertTrue(threat.observe(139, 3.8, 90));
        assertFalse(threat.observe(140, 4.1, 90));
        assertFalse(threat.observe(141, 3.8, -1));
        assertFalse(threat.observe(142, 3.8, 90));
    }

    @Test
    void approachOrNewDamageCanReopenAnObstructedTarget() {
        AutomaticThreats.Obstruction threat = new AutomaticThreats.Obstruction(100, 5, -1);

        assertFalse(threat.observe(140, 5, -1));
        assertTrue(threat.observe(141, 4, -1));
        assertFalse(threat.observe(181, 4, -1));
        assertTrue(threat.observe(182, 4, 172));
    }
}
