package com.strata.tactics;

/** Counts only ticks of the active order. Teleports invalidate a reference, never renew the budget. */
final class AttackProgress {
    private int idle;
    private double best = Double.POSITIVE_INFINITY;
    private int lastHit = -1;

    int observe(double gap, int dealtHitTick, boolean displaced, boolean advanced) {
        if (displaced) best = gap;
        boolean hit = dealtHitTick > lastHit;
        if (hit) lastHit = dealtHitTick;
        if (hit || advanced || gap < best - .5) {
            best = gap;
            idle = 0;
        } else idle++;
        return idle;
    }

    boolean reroute() { return idle >= 50; }
    boolean exhausted() { return idle >= 160; }
    static boolean defer(boolean locked, double ticks, boolean impossible) {
        return locked && (ticks > 100 || impossible);
    }
}
