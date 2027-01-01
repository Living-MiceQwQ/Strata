package com.strata.navigation;

/** Estimates include departure, approach and landing. Keep a second outbound budget for the return. */
public record FlightBudget(int ticks, int wear, int rockets) {
    public static FlightBudget estimate(double distance, double climb, int burn, boolean drop) {
        // Allow an extra wear interval for turns during descent. The native glide can
        // end 16 blocks short, so budget a final walk plus gear and launch setup.
        int airborne = (int)Math.ceil(distance / 1.45 + climb + 64);
        int fires = drop ? 0 : 1 + (int)Math.ceil((climb + distance / 9) / Math.max(10, burn));
        return new FlightBudget(airborne + 100, (airborne + 19) / 20, fires);
    }

    public long requiredWear(int legs) { return 2L * legs * wear + 10; }
    public long requiredRockets(int legs) { return 2L * legs * rockets + 8; }

    public boolean supplied(int usable, int count) {
        return supplied(usable, count, 1);
    }

    public boolean supplied(int usable, int count, int legs) {
        return legs > 0 && usable >= requiredWear(legs) && count >= requiredRockets(legs);
    }

    public boolean worthwhile(double groundTicks) {
        double saved = groundTicks - ticks;
        return saved >= 200 && saved >= groundTicks * .15;
    }
}
