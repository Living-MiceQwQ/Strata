package com.strata.tactics;

/** Runtime switches for the experimental same-body tactical layer. */
public final class TacticalSettings {

    private static final String ENABLED_PROPERTY = "strata.vex.tactics.enabled";
    private static final String PVP_PROPERTY = "strata.vex.pvp.enabled";
    private static final String SHIELD_PROPERTY = "strata.vex.shield.enabled";
    private static final String HEALING_PROPERTY = "strata.vex.healing.enabled";
    private static final String RANGED_PROPERTY = "strata.vex.ranged.enabled";

    private TacticalSettings() {}

    /** The tactical backend remains opt-in while the server rollout is being staged. */
    public static boolean enabled() {
        return Boolean.parseBoolean(System.getProperty(ENABLED_PROPERTY, "false"));
    }

    /** PvP is opt-in and only reacts to a player who has exchanged damage with the body. */
    public static boolean pvpEnabled() {
        return enabled() && Boolean.parseBoolean(System.getProperty(PVP_PROPERTY, "false"));
    }

    public static boolean shieldEnabled() {
        return enabled() && Boolean.parseBoolean(System.getProperty(SHIELD_PROPERTY, "true"));
    }

    public static boolean healingEnabled() {
        return enabled() && Boolean.parseBoolean(System.getProperty(HEALING_PROPERTY, "true"));
    }

    public static boolean rangedEnabled() {
        return enabled() && Boolean.parseBoolean(System.getProperty(RANGED_PROPERTY, "true"));
    }
}
