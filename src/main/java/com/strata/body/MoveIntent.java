package com.strata.body;

/**
 * What the agent wants its body to do this tick.
 *
 * <p>Movement is a per-tick intent, not a state change: the body only does what the
 * current tick asks for, so a task that forgets to call {@link BodyPort#move} stops
 * walking instead of coasting on a held key.
 */
public record MoveIntent(boolean forward, boolean back, boolean left, boolean right,
                         boolean jump, boolean sneak, boolean sprint) {

    public static final MoveIntent IDLE = new MoveIntent(false, false, false, false, false, false, false);
    public static final MoveIntent FORWARD = new MoveIntent(true, false, false, false, false, false, false);

    public static MoveIntent idle() {
        return IDLE;
    }
}
