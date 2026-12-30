package com.strata.navigation;

import com.strata.tactics.SpawnerPolicy;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.strata.navigation.SurvivalPolicy.*;

class SurvivalResponseTest {
    @Test void woundedOrOutnumbered() {
        assertTrue(guardMelee(10,1,3.8,false,false));
        assertFalse(guardMelee(11,1,3.8,false,false));
        assertTrue(guardMelee(20,2,3.8,false,false));
        assertFalse(guardMelee(5,2,4,false,false));
    }

    @Test void guardWindowEndsOnFlank() {
        assertTrue(guardMelee(12,1,4,false,true));
        assertFalse(guardMelee(4,3,2,true,true));
    }

    @Test void bridgeNeedsStockAndNearBank() {
        assertFalse(shortSpan(0,5));
        assertTrue(shortSpan(6,6));
        assertFalse(shortSpan(7,8));
        assertFalse(shortSpan(5,4));
    }

    @Test void pillarNeedsTimeAndMaterials() {
        assertEquals(0,pillarHeight(1,5,2));
        assertEquals(3,pillarHeight(3,3.99,2));
        assertEquals(0,pillarHeight(3,5,1));
        assertEquals(2,pillarHeight(2,4,2));
        assertEquals(3,pillarHeight(64,8,3));
        assertEquals(0,pillarHeight(64,9,3));
    }

    @Test void defaultsAndOverridesArePerBot() {
        var a = new SpawnerPolicy();
        var b = new SpawnerPolicy();
        assertTrue(a.permits("silverfish"));
        assertFalse(a.permits("blaze"));
        assertFalse(a.permits("unknown"));
        a.overrides.put("zombie",false);
        assertFalse(a.permits("zombie"));
        assertTrue(b.permits("zombie"));
        a.overrides.remove("zombie");
        assertTrue(a.permits("zombie"));
    }
}
