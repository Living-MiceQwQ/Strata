package com.strata.navigation;

import it.unimi.dsi.fastutil.longs.Long2DoubleMap;
import it.unimi.dsi.fastutil.longs.Long2DoubleMaps;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;

/**
 * Zero-boxing, bounded heuristic cost merging for TripMemory so large path searches
 * never stall the Minecraft server main thread.
 */
public final class TripMemoryHelper {
    /** Hard cap on memorized heuristic cells per trip to bound memory and clone cost. */
    public static final int MAX_RAISED_CELLS = 32_768;
    /** Hard main-thread time budget per merge call (2 ms). */
    public static final long MAX_MERGE_NANOS = 2_000_000L;

    private TripMemoryHelper() {}

    /**
     * Merges {@code incoming} into {@code target} using single-probe lookups (preserving
     * FastUtil's {@code 0.0} default return value expected by {@code AStar}) and stops early
     * once the cell cap or {@link #MAX_MERGE_NANOS} wall budget is reached.
     */
    public static boolean merge(Long2DoubleOpenHashMap target, Long2DoubleMap incoming, int maxCells) {
        return merge(target, incoming, maxCells, MAX_MERGE_NANOS);
    }

    public static boolean merge(Long2DoubleOpenHashMap target, Long2DoubleMap incoming, int maxCells, long budgetNanos) {
        if (incoming == null || incoming.isEmpty()) {
            return false;
        }
        int cap = Math.max(1, maxCells);
        long start = System.nanoTime();
        long budget = Math.max(100_000L, budgetNanos);
        boolean bounded = budgetNanos < Long.MAX_VALUE;
        boolean changed = false;
        int scanned = 0;
        var iterator = Long2DoubleMaps.fastIterator(incoming);
        while (iterator.hasNext()) {
            if ((++scanned & 255) == 0 && ((bounded && System.nanoTime() - start >= budget) || (target.size() >= cap && scanned >= cap))) {
                break;
            }
            var entry = iterator.next();
            long key = entry.getLongKey();
            double value = entry.getDoubleValue();
            double current = target.get(key);
            if (current > 0.0) {
                if (value > current) {
                    target.put(key, value);
                    changed = true;
                }
            } else if (value > 0.0 && target.size() < cap) {
                target.put(key, value);
                changed = true;
            }
        }
        return changed;
    }

    /** Allocates a pre-sized map when {@code existing} is empty and {@code incomingSize} is large. */
    public static Long2DoubleOpenHashMap prepareTarget(Long2DoubleOpenHashMap existing, int incomingSize, int maxCells) {
        if (existing.isEmpty() && incomingSize > 64) {
            int expected = Math.min(incomingSize, Math.max(64, maxCells));
            return new Long2DoubleOpenHashMap(expected, 0.75f);
        }
        return existing;
    }

    /** Fast native-array clone with no entry boxing or rehashing. */
    public static Long2DoubleOpenHashMap fastClone(Long2DoubleOpenHashMap source) {
        return source.clone();
    }
}
