package com.strata.navigation;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SurvivalPolicyTest {
    @Test
    void pursuitResetsGrace() {
        SurvivalPolicy.Grace g = new SurvivalPolicy.Grace();
        assertFalse(g.done(0, false));
        assertFalse(g.done(99, false));
        assertFalse(g.done(100, true));
        assertFalse(g.done(101, false));
        assertFalse(g.done(200, false));
        assertTrue(g.done(201, false));
    }

    @Test
    void threatPrediction() {
        var mob = new SurvivalPolicy.Source(0, 0, 0, 0.2, 0, 0.25, 3, 6, true, 1);
        assertTrue(mob.damage(6, 0, 0, 20, true) > mob.damage(6, 0, 0, 0, true));
        assertTrue(mob.damage(6, 0, 0, 20, true) > mob.damage(6, 0, 0, 20, false));
        assertTrue(mob.damage(6, 0, 0, 20, true) > mob.damage(6, 0, 0, 121, true));
        assertTrue(SurvivalPolicy.reject(8, 6, false));
        assertFalse(SurvivalPolicy.reject(8, 25, false));
        assertFalse(SurvivalPolicy.reject(8, 6, true));
    }

    @Test
    void budgetAndTools() {
        assertTrue(SurvivalPolicy.dive(300, 80, 80, 80));
        assertFalse(SurvivalPolicy.dive(299, 80, 80, 80));
        assertFalse(SurvivalPolicy.warn(false, 1f / 99));
        assertFalse(SurvivalPolicy.warn(false, 1f / 100));
        assertTrue(SurvivalPolicy.warn(false, 1f / 101));
        assertFalse(SurvivalPolicy.warn(true, 1f / 101));
        assertFalse(SurvivalPolicy.warn(false, 0));
        assertEquals(5, SurvivalPolicy.fuel(7, 200, 0, 0, 300));
        assertEquals(7, SurvivalPolicy.fuel(10, 200, 0, 0, 300));
        assertEquals(0, SurvivalPolicy.fuel(2, 200, 100, 300, 300));
        assertTrue(SurvivalPolicy.night(13000));
        assertFalse(SurvivalPolicy.night(24000));
        assertEquals(3, SurvivalPolicy.pillarHeight(10, 2.0, 3));
        assertEquals(0, SurvivalPolicy.pillarHeight(1, 2.0, 3));
        assertEquals(0, SurvivalPolicy.pillarHeight(10, 9.0, 3));
        assertEquals(0, SurvivalPolicy.pillarHeight(10, 2.0, 1));
    }

    @Test
    void executionHasItsOwnMargin() {
        assertFalse(SurvivalPolicy.executionAir(29.99));
        assertTrue(SurvivalPolicy.executionAir(30));
        assertTrue(SurvivalPolicy.executionAir(59));
        assertFalse(SurvivalPolicy.dive(59, 0, 0, 0));
    }

    @Test
    void surfaceCyclesOnlyResetOnRealWork() {
        var work = new DiveWork();
        work.surfaced();
        work.progress(0);
        assertFalse(work.stalled());
        work.surfaced();
        assertTrue(work.stalled());
        work.progress(1);
        assertFalse(work.stalled());
    }

    @Test
    void progressSurvivesReplanning() {
        var p = new SurvivalPolicy.Progress();
        assertEquals(0, p.advance(4, 0));
        for (int i = 1; i < 800; i++) assertEquals(i == 400 ? 1 : 0, p.advance(5, 0));
        assertEquals(2, p.advance(5, 0));
        assertEquals(0, p.advance(3, 0));
    }
}
