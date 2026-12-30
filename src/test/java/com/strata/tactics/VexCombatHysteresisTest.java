package com.strata.tactics;

import org.junit.jupiter.api.Test;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class VexCombatHysteresisTest {
    @Test
    void losGraceHoldsForTwoSecondsOnly() {
        assertEquals(40L, VexCombatChain.LOS_GRACE_TICKS);
        assertTrue(VexCombatChain.withinLosGrace(100L, 100L));
        assertTrue(VexCombatChain.withinLosGrace(140L, 100L));
        assertFalse(VexCombatChain.withinLosGrace(141L, 100L));
        assertFalse(VexCombatChain.withinLosGrace(100L, Long.MIN_VALUE));
    }

    @Test
    void releaseCooldownLastsThreeSecondsUnlessHitByTarget() {
        assertEquals(60L, VexCombatChain.RELEASE_COOLDOWN_TICKS);
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        assertTrue(VexCombatChain.inReleaseCooldown(a, a, 120L, 160L, false));
        assertFalse(VexCombatChain.inReleaseCooldown(a, a, 160L, 160L, false));
        assertFalse(VexCombatChain.inReleaseCooldown(a, a, 120L, 160L, true));
        assertFalse(VexCombatChain.inReleaseCooldown(b, a, 120L, 160L, false));
    }
}
