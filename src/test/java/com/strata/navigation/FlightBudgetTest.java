package com.strata.navigation;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlightBudgetTest {
    @Test void exactRoundTripAndReserveRequiredForBothResources() {
        var leg = FlightBudget.estimate(152,16,10,false);
        assertEquals(new FlightBudget(285,10,5),leg);
        assertTrue(leg.supplied(30,18));
        assertFalse(leg.supplied(29,100));
        assertFalse(leg.supplied(400,17));
        assertFalse(leg.supplied(30,17));
        assertFalse(leg.supplied(30,18,3));
        assertTrue(leg.supplied(70,38,3));
    }

    @Test void bothSavingsThresholdsAreInclusive() {
        assertTrue(new FlightBudget(800,0,0).worthwhile(1000));
        assertFalse(new FlightBudget(801,0,0).worthwhile(1000));
        assertTrue(new FlightBudget(1700,0,0).worthwhile(2000));
        assertFalse(new FlightBudget(1701,0,0).worthwhile(2000));
    }
}
