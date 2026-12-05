package com.strata.tactics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VexTacticalPolicyTest {

    @Test
    void ordinaryFoodDoesNotStartWhenHungerIsFull() {
        assertEquals(VexTacticalMode.SHIELD,
                VexTacticalPolicy.chooseMode(0.4, 20, true, false, true, false, true, 3.0));
    }

    @Test
    void goldenAppleCanStartHealingAtFullHunger() {
        assertEquals(VexTacticalMode.HEAL,
                VexTacticalPolicy.chooseMode(0.4, 20, true, true, true, false, true, 3.0));
    }

    @Test
    void rangedModeRequiresTheOuterDistance() {
        assertEquals(VexTacticalMode.RANGED,
                VexTacticalPolicy.chooseMode(1.0, 20, false, false, false, true, true, 8.0));
        assertEquals(VexTacticalMode.MELEE,
                VexTacticalPolicy.chooseMode(1.0, 20, false, false, false, true, true, 3.0));
    }
}
