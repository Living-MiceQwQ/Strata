package com.strata.tactics;

/** Runtime switches for Vex execution on the Numen body. */
public final class TacticalSettings {

    private static final String ENABLED_PROPERTY = "strata.vex.tactics.enabled";
    private static final String SHIELD_PROPERTY = "strata.vex.shield.enabled";
    private static final String HEALING_PROPERTY = "strata.vex.healing.enabled";
    private static final String RANGED_PROPERTY = "strata.vex.ranged.enabled";

    private TacticalSettings() {}

    /** Operators can disable Vex execution for compatibility checks. */
    public static boolean enabled() {
        return Boolean.parseBoolean(System.getProperty(ENABLED_PROPERTY, "true"));
    }

    public static boolean combatMovementGuards() {
        return Boolean.getBoolean("strata.vex.combatMovementGuards");
    }

    public static boolean shieldEnabled() {
        return enabled() && Boolean.parseBoolean(System.getProperty(SHIELD_PROPERTY, "true"));
    }

    public static boolean healingEnabled() {
        return enabled() && Boolean.parseBoolean(System.getProperty(HEALING_PROPERTY, "true"));
    }

    public static boolean maySpendTacticalPearl(int inventoryCount) {
        return inventoryCount >= 16;
    }

    public static boolean rangedEnabled() {
        return enabled() && Boolean.parseBoolean(System.getProperty(RANGED_PROPERTY, "true"));
    }
}
