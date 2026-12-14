package com.strata.navigation;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SwimStopTest {
    @Test void oneDoorCanCoverSeveralDivesOnlyWhenEveryGapFits() {
        assertEquals(180, SwimStop.firstStop(240, 220, 540, List.of(80, 180, 340)));
        assertEquals(-1, SwimStop.firstStop(240, 220, 540, List.of(80, 180, 420)));
        assertEquals(-1, SwimStop.firstStop(240, 220, 220, List.of(80)));
        assertEquals(-1, SwimStop.firstStop(90, 220, 320, List.of(100, 180)));
    }
}
