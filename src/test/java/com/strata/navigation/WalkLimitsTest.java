package com.strata.navigation;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class WalkLimitsTest {
    @Test void inclusiveAndScoped() {
        var b=WalkLimits.read(Map.of("y_range",Map.of("min",-60,"max",80)));
        assertTrue(b.contains(-60));
        assertTrue(b.contains(80));
        assertFalse(b.contains(81));
        assertThrows(IllegalStateException.class,()->WalkLimits.apply(b,()-> {
            assertSame(b,WalkLimits.current());
            throw new IllegalStateException();
        }));
        assertNull(WalkLimits.current());
    }
    @Test void rejectsInvertedAndFractionalBounds() {
        for (var low:java.util.List.of(3,0.5))
            assertThrows(com.dwinovo.numen.script.ApiError.class,()->WalkLimits.read(Map.of("y_range",Map.of("min",low,"max",2))));
    }
    @Test void stagesPureHeightWalksInTwentyTwoBlockSteps() {
        assertEquals(21, WalkLimits.nextHeightStage(43, -54, null));
        assertEquals(-28, WalkLimits.nextHeightStage(-50, 60, null));
        assertNull(WalkLimits.nextHeightStage(43, 20, null));
        assertNull(WalkLimits.nextHeightStage(43, 43, null));
        var band = new WalkLimits(-10, 50);
        assertEquals(-10, WalkLimits.nextHeightStage(10, -54, band));
    }
}
