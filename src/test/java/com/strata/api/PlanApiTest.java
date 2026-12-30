package com.strata.api;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlanApiTest {
    @Test
    void backgroundMarkerBelongsOnlyToTheNextCallOfThatProgram() {
        assertEquals("call#fragment#10", PlanApi.following("call#fragment#9"));
        assertNotEquals("other#10", PlanApi.following("call#9"));
    }
}
