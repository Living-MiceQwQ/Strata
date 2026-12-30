package com.strata.tactics;

/**
 * General bow/crossbow range and shoot-vs-approach decision rules.
 * Not specialized to any boss, structure, or dimension.
 */
public final class RangedTactics {
    /** Full-draw vanilla bow effective range (speed 3.0, drag 0.99, gravity 0.05 easily exceeds 72 blocks). */
    public static final double MAX_BOW_RANGE = 72.0;
    public static final double MIN_BOW_RANGE = 8.0;
    public static final double IDEAL_BOW_RANGE = 12.0;
    /** Approximate vanilla arrow angular spread per block of distance (1-sigma lateral error). */
    private static final double SPREAD_PER_BLOCK = 0.0075;
    /** Average ticks for a full draw-aim-release cycle including settle time. */
    public static final double DEFAULT_SHOT_CYCLE_TICKS = 28.0;
    /** Opportunity cost penalty per block placed/broken during a combat approach. */
    public static final double EDIT_PENALTY_TICKS = 25.0;

    private RangedTactics() {}

    /**
     * Estimates single-shot hit probability accounting for vanilla arrow dispersion.
     * Even long shots remain worth taking when approaching is costly.
     */
    public static double hitProbability(double distance, double targetRadius) {
        double safeDist = Math.max(1.0, distance);
        double safeRadius = Math.max(0.25, targetRadius);
        double sigma = SPREAD_PER_BLOCK * safeDist;
        double p = 1.0 - Math.exp(-(safeRadius * safeRadius) / (2.0 * sigma * sigma + 1e-6));
        return Math.clamp(p, 0.12, 0.98);
    }

    /** Expected ticks to score one hit from the given distance. */
    public static double expectedShotTicks(double distance, double targetRadius, double shotCycleTicks) {
        return Math.max(1.0, shotCycleTicks) / hitProbability(distance, targetRadius);
    }

    /**
     * Returns true when shooting immediately from the current clear position has lower expected
     * time-to-hit than moving/editing blocks to close distance first.
     */
    public static boolean shouldShootNow(double currentDist, double targetRadius,
                                         double approachMoveTicks, int approachEdits, double approachDist) {
        double shootHere = expectedShotTicks(currentDist, targetRadius, DEFAULT_SHOT_CYCLE_TICKS);
        double closeAndShoot = Math.max(0.0, approachMoveTicks)
                + Math.max(0, approachEdits) * EDIT_PENALTY_TICKS
                + expectedShotTicks(approachDist, targetRadius, DEFAULT_SHOT_CYCLE_TICKS);
        return shootHere <= closeAndShoot;
    }

    /** Effective draw ticks: full 20-tick draw for long-range arcs (> 28 blocks), 15 ticks at closer range. */
    public static int requiredBowDrawTicks(double distance) {
        return distance > 28.0 ? 20 : 15;
    }
}
