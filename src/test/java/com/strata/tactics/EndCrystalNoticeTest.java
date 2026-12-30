package com.strata.tactics;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EndCrystalNoticeTest {
    @Test
    void mainIslandBoundaryUsesExact300Radius() {
        assertTrue(EndCrystalNotice.onMainIsland(0, 0));
        assertTrue(EndCrystalNotice.onMainIsland(300, 0));
        assertTrue(EndCrystalNotice.onMainIsland(212, 212)); // 212^2 * 2 = 89888 <= 90000
        assertFalse(EndCrystalNotice.onMainIsland(301, 0));
        assertFalse(EndCrystalNotice.onMainIsland(213, 213)); // 213^2 * 2 = 90738 > 90000
    }

    @Test
    void horizontalDragonDistanceUses300EuclideanThreshold() {
        assertTrue(EndCrystalNotice.withinHoriz300(100, 100, 400, 100));
        assertFalse(EndCrystalNotice.withinHoriz300(100, 100, 401, 100));
    }

    @Test
    void formatsZeroAndRemainingCrystalLists() {
        assertEquals("End crystals remaining on main island: 0.", EndCrystalNotice.formatRemaining(List.of()));
        assertEquals("End crystals remaining on main island (2): (12,98,-30), (-42,103,8).",
                EndCrystalNotice.formatRemaining(List.of(new BlockPos(12, 98, -30), new BlockPos(-42, 103, 8))));
    }
}
