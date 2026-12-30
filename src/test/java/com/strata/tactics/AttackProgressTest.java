package com.strata.tactics;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AttackProgressTest {
    @Test void wallJumpingAndTeleportDoNotRenewTheOrder() {
        var p = new AttackProgress();
        p.observe(30,-1,false,false);
        for (int i=1;i<=160;i++) {
            int gap = i < 55 ? 30 : 18;
            assertEquals(i,p.observe(gap,-1,i==55,false));
            assertEquals(i>=50,p.reroute());
            assertEquals(i>=160,p.exhausted());
        }
    }

    @Test void actualHitNewRouteStepAndClosingDistanceAreProgress() {
        var p = new AttackProgress();
        p.observe(12,-1,false,false);
        for (int i=0;i<70;i++) p.observe(12,-1,false,false);
        assertEquals(0,p.observe(14,-1,false,true));
        assertEquals(1,p.observe(14,-1,false,false));
        assertEquals(0,p.observe(12,-1,false,false));
        assertEquals(0,p.observe(12,55,false,false));
        assertEquals(1,p.observe(12,55,false,false));
    }

    @Test void oneThrowAtSixteenDisablesTheNextThrow() {
        assertTrue(TacticalSettings.maySpendTacticalPearl(17));
        assertTrue(TacticalSettings.maySpendTacticalPearl(16));
        assertFalse(TacticalSettings.maySpendTacticalPearl(15));
        assertFalse(TacticalSettings.maySpendTacticalPearl(0));
    }

    @Test void onlyLockedTargetsAreHandedOff() {
        assertFalse(AttackProgress.defer(false,500,true));
        assertFalse(AttackProgress.defer(true,100,false));
        assertTrue(AttackProgress.defer(true,100.1,false));
        assertTrue(AttackProgress.defer(true,0,true));
    }
}
