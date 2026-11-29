package com.strata.tactics;

/** Runtime switches for the experimental same-body tactical layer. */
public final class TacticalSettings {

    private static final String ENABLED_PROPERTY = "strata.vex.tactics.enabled";

    private TacticalSettings() {}

    /** Disabled until the phase-3 server scenarios explicitly enable the backend. */
    public static boolean enabled() {
        return Boolean.parseBoolean(System.getProperty(ENABLED_PROPERTY, "false"));
    }
}
