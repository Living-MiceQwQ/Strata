package com.strata.tactics;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AttackProgressTest {
    @Test void wallJumpingAndTeleportDoNotRenewTheOrder() {
        var p = new AttackProgress();
        p.observe(30,-1,false,false);
        for (int i=1;i<=320;i++) {
            int gap = i < 55 ? 30 : 18;
            assertEquals(i,p.observe(gap,-1,i==55,false));
            assertEquals(i>=160,p.reroute());
            assertEquals(i>=320,p.exhausted());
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

    @Test void progressCancelsPendingTransferAndFailure() {
        var p = new AttackProgress();
        p.observe(40,-1,false,false);
        for (int i=1; i<=167; i++) {
            p.observe(40,-1,false,false);
            assertEquals(i < 160 ? AttackProgress.Decision.NATIVE : AttackProgress.Decision.PLAN,
                    p.decide(false,false,false));
            assertEquals(AttackProgress.Decision.NATIVE, p.decide(true,false,false));
            assertEquals(AttackProgress.Decision.NATIVE, p.decide(false,true,false));
            assertEquals(AttackProgress.Decision.NATIVE, p.decide(false,false,true));
        }
        assertEquals(0, p.observe(40,167,false,false));
        for (int i=1; i<320; i++) p.observe(40,167,false,false);
        assertFalse(p.exhausted());
        assertEquals(0,p.observe(40,168,false,false));
        for (int i=1; i<=320; i++) p.observe(40,168,false,false);
        assertEquals(AttackProgress.Decision.NATIVE, p.decide(true,false,false));
        assertEquals(AttackProgress.Decision.FINISH, p.decide(false,false,false));
    }

    @Test void onlyNetClosingByTheAttackerRefreshesPursuit() {
        var p = new AttackProgress();
        p.pursuit(30,0,-1,false,false);
        assertEquals(1,p.pursuit(23,0,-1,false,false));
        assertEquals(2,p.pursuit(22.6,.4,-1,false,false));
        assertEquals(3,p.pursuit(23,-.4,-1,false,false));
        assertEquals(0,p.pursuit(22,.9,-1,false,false));
        assertEquals(1,p.pursuit(10,12,-1,true,false));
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
