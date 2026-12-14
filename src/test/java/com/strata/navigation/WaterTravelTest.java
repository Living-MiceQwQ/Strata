package com.strata.navigation;

import com.dwinovo.numen.pathing.plan.Breath;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WaterTravelTest {
    @Test
    void aSingleStableBreathingCellCanConnectTwoLongDives() {
        Breath lungs = new Breath(80, 300, 0, 0, false);
        var air = new Breath.Air(80, 0, 220);
        assertFalse(lungs.lasts(lungs.after(air, true, 160)));
        assertEquals(55, WaterTravel.waitTicks(lungs, air, true));
        assertEquals(0, WaterTravel.waitTicks(lungs, air, false));
        assertEquals(0, WaterTravel.waitTicks(lungs, Breath.UNLIMITED, true));
        var rested = lungs.after(air, false, 55);
        assertTrue(lungs.lasts(lungs.after(rested, true, 160)));
        assertFalse(lungs.lasts(lungs.after(rested, true, 310)));
        assertTrue(PlannedWater.fits(110, 80));
        assertFalse(PlannedWater.fits(109, 80));
    }

    @Test
    void waitingOrWorkingInWaterOffsetsJustTheCurrent() {
        Vec3 before = new Vec3(0.16, -0.04, 0.2);
        Vec3 swept = before.add(0.01, -0.01, 0.02);
        assertEquals(before, WaterTravel.motion(before, swept, true, false));
        assertEquals(swept, WaterTravel.motion(before, swept, true, true));
        assertEquals(swept, WaterTravel.motion(before, swept, false, false));
    }
}
