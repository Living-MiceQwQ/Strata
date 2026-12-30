package com.strata.navigation;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TripMemoryHelperTest {
    @Test
    void mergesHigherValuesOnlyAndRespectsCellCap() {
        var target = new Long2DoubleOpenHashMap();
        target.put(1L, 5.0);

        var incoming = new Long2DoubleOpenHashMap();
        incoming.put(1L, 3.0); // lower — ignored
        incoming.put(2L, 8.0); // new — fills cap
        incoming.put(3L, 9.0); // new — one of {2, 3} fits, the other is capped

        assertTrue(TripMemoryHelper.merge(target, incoming, 2));
        assertEquals(5.0, target.get(1L));
        assertEquals(2, target.size());
        assertTrue(target.containsKey(2L) ^ target.containsKey(3L));

        // Same or lower values produce no update.
        assertFalse(TripMemoryHelper.merge(target, incoming, 2));

        // Existing keys can still be raised even at cap.
        var raiseExisting = new Long2DoubleOpenHashMap();
        raiseExisting.put(1L, 12.0);
        assertTrue(TripMemoryHelper.merge(target, raiseExisting, 2));
        assertEquals(12.0, target.get(1L));
    }

    @Test
    void largeMergeCompletesWellUnderFrameBudgetAndClonesFast() {
        int count = 200_000;
        var incoming = new Long2DoubleOpenHashMap(count, 0.75f);
        for (int i = 0; i < count; i++) {
            incoming.put(i + 1L, (i % 50) + 1.0);
        }
        long start = System.nanoTime();
        var target = TripMemoryHelper.prepareTarget(new Long2DoubleOpenHashMap(), incoming.size(),
                TripMemoryHelper.MAX_RAISED_CELLS);
        assertTrue(TripMemoryHelper.merge(target, incoming, TripMemoryHelper.MAX_RAISED_CELLS, Long.MAX_VALUE));
        var cloned = TripMemoryHelper.fastClone(target);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;

        assertEquals(TripMemoryHelper.MAX_RAISED_CELLS, target.size());
        assertEquals(target.size(), cloned.size());
        assertTrue(elapsedMs < 200L, "Expected fast bounded merge + clone, took " + elapsedMs + " ms");
    }

    @Test
    void hardTimeBudgetStopsEarlyAndKeepsZeroDefault() {
        int count = 200_000;
        var incoming = new Long2DoubleOpenHashMap(count, 0.75f);
        for (int i = 0; i < count; i++) {
            incoming.put(i + 1L, 10.0);
        }
        var target = new Long2DoubleOpenHashMap();
        assertEquals(0.0, target.defaultReturnValue());
        long start = System.nanoTime();
        TripMemoryHelper.merge(target, incoming, TripMemoryHelper.MAX_RAISED_CELLS, 2_000_000L);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
        assertEquals(0.0, target.defaultReturnValue());
        assertTrue(target.size() <= TripMemoryHelper.MAX_RAISED_CELLS);
        assertTrue(elapsedMs < 50L, "Expected budgeted merge to return fast, took " + elapsedMs + " ms");
    }
}
