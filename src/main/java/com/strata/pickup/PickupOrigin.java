package com.strata.pickup;

import java.util.UUID;

/** Deliberately targeted resources retain their provenance after the task ends. */
public record PickupOrigin(UUID actor, boolean discarded, boolean requested) {
    public PickupOrigin(UUID actor, boolean discarded) { this(actor, discarded, false); }
    public static PickupOrigin requested(UUID actor) { return new PickupOrigin(actor, false, true); }
    public static final int RADIUS = 8;
    public static final PickupOrigin UNCLAIMED = new PickupOrigin(null, false);

    public static PickupOrigin earned(UUID actor) {
        return new PickupOrigin(actor, false);
    }

    public static PickupOrigin discarded(UUID actor) {
        return new PickupOrigin(actor, true);
    }

    public boolean selfDiscard(UUID bot) {
        return discarded && bot.equals(actor);
    }

    public boolean pursue(UUID bot, double distanceSquared, boolean wanted) {
        return !selfDiscard(bot) && (requested && bot.equals(actor)
                || wanted && (bot.equals(actor) || distanceSquared <= RADIUS * RADIUS));
    }

    public boolean canMerge(PickupOrigin other) {
        return equals(other);
    }
}
