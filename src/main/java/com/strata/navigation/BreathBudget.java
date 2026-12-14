package com.strata.navigation;

/** All estimates are in game ticks, including the current oxygen bonus and potion effects. */
record BreathBudget(double remaining) {
    private static final int MARGIN = 30;

    enum Strategy { SWIM, DOOR, TRAIL, DIG, CRAFT }

    boolean mustSurface(double swim) {
        return Double.isFinite(remaining) && remaining <= swim + MARGIN;
    }

    boolean mustSurface(double swim, double alternate) {
        return mustSurface(Double.isFinite(swim) ? swim : alternate);
    }

    /** The margin decides when to start. The rescue itself may use the entire remaining supply. */
    Strategy choose(double swim, double door, double trail, double dig, double craft) {
        double[] ticks = {swim, door, trail, dig, craft};
        Strategy fastest = null;
        double best = Double.POSITIVE_INFINITY;
        for (Strategy action : Strategy.values()) {
            double cost = ticks[action.ordinal()];
            if (!Double.isFinite(cost)) continue;
            if (cost <= remaining) return action;
            if (action != Strategy.CRAFT && cost < best) {
                fastest = action;
                best = cost;
            }
        }
        return fastest;
    }
}
