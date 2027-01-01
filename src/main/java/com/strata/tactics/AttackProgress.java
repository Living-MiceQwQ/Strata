package com.strata.tactics;

/** Counts only ticks of the active order. Teleports invalidate a reference, never renew the budget. */
final class AttackProgress {
    static final int HANDOFF = 160;
    static final int STALLED = 320;
    private int idle;
    private static final int MANEUVER_GRACE = 20;
    private int maneuverTicks;
    private double best = Double.POSITIVE_INFINITY;
    private int lastHit = -1;
    private double ownClosing;

    int pursuit(double gap, double ownDelta, int hit, boolean displaced, boolean advanced) {
        if (!Double.isFinite(best) || displaced) ownClosing = 0;
        else ownClosing += ownDelta;
        boolean closed = !Double.isFinite(best) || ownClosing > .5 && gap < best - .5;
        return update(gap, hit, displaced, advanced || closed);
    }

    int observe(double gap, int dealtHitTick, boolean displaced, boolean advanced) {
        return update(gap, dealtHitTick, displaced, advanced || !displaced && gap < best - .5);
    }

    private int update(double gap, int dealtHitTick, boolean displaced, boolean advanced) {
        if (displaced) best = gap;
        if (dealtHitTick > lastHit || advanced) {
            lastHit = Math.max(lastHit, dealtHitTick);
            best = gap;
            ownClosing = 0;
            maneuverTicks = 0;
            idle = 0;
        } else idle++;
        return idle;
    }

    boolean reroute() { return idle >= HANDOFF; }
    boolean exhausted() { return idle >= STALLED; }
    boolean crystalExhausted() { return idle >= 160; }

    // Spend one shared allowance per stalled pursuit, including retries and changes of stance.
    boolean protect(NativeAction action, boolean flanking) {
        if (action.committed()) return true;
        if (action != NativeAction.MANEUVER && !flanking) return false;
        if (maneuverTicks >= MANEUVER_GRACE) return false;
        maneuverTicks++;
        return true;
    }

    enum Decision { NATIVE, PLAN, FINISH }
    Decision decide(boolean committed, boolean opportunity, boolean recentlyHit) {
        if (committed) return Decision.NATIVE;
        if (exhausted()) return Decision.FINISH;
        return reroute() && !opportunity && !recentlyHit ? Decision.PLAN : Decision.NATIVE;
    }

    static boolean defer(boolean locked, double ticks, boolean impossible) {
        return locked && (ticks > 100 || impossible);
    }
}
