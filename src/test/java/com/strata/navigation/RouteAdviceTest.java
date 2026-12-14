package com.strata.navigation;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RouteAdviceTest {
    @Test
    void needsFortyConnectedNavigableSurfaceBlocks() {
        var run = new RouteAdvice.Channel();
        for (int x = 0; x < 39; x++) assertFalse(run.visit(new BlockPos(x, 62, 4)));
        assertFalse(run.visit(null)); // Headroom interrupted.
        assertFalse(run.visit(new BlockPos(40, 62, 4)));
        assertFalse(run.visit(new BlockPos(40, 61, 4))); // Dive.
        for (int x = 60; x < 99; x++) assertFalse(run.visit(new BlockPos(x, 62, 4)));
        assertTrue(run.visit(new BlockPos(99, 62, 4)));
    }

    @Test
    void protectsOnlyTheLastSafePieceFromAutomaticReplacementInTheNether() {
        assertTrue(RouteAdvice.protect(true, true, 1, false));
        assertFalse(RouteAdvice.protect(false, true, 1, false));
        assertFalse(RouteAdvice.protect(true, false, 1, false));
        assertFalse(RouteAdvice.protect(true, true, 2, false));
        assertFalse(RouteAdvice.protect(true, true, 1, true));
    }
}
