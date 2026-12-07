package com.strata.api;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NativeLuaEntriesTest {
    @Test
    void migratingHintsDoesNotChangeOtherNames() {
        String text = "numen.move.walk(p) numen.move.walking(p) numen.move.walk.extra. Call numen.work.dig.";
        assertEquals("strata.vex.travel(p) numen.move.walking(p) numen.move.walk.extra. Call strata.vex.mine.",
                NativeLuaEntries.updateReferences(text));
    }

    @Test
    void savedWalkKeepsExactArrival() {
        String replay = NativeLuaEntries.resumeCall("numen.move.walk({x = 10, y = 64, z = -3})");
        assertFalse(replay.contains("numen.move.walk"));
        assertTrue(replay.contains("strata.vex.travel(destination, distance or 0)"));
        assertTrue(replay.endsWith("resume({x = 10, y = 64, z = -3})"));
    }

    @Test
    void savedDigKeepsTheCountAndTheCellList() {
        String args = "({x = 5, y = 64, z = 1}, {x = 6, y = 64, z = 1}, {count = 1})";
        String replay = NativeLuaEntries.resumeCall("numen.work.dig" + args);
        assertTrue(replay.contains("strata.vex.mine(cells, {count = count, track_drops = true})"));
        assertTrue(replay.endsWith("resume" + args));
        assertEquals("numen.inv.make('minecraft:torch')",
                NativeLuaEntries.resumeCall("numen.inv.make('minecraft:torch')"));
    }
}
