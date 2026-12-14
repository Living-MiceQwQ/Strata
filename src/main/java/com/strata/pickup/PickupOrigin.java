package com.strata.pickup;

import java.util.UUID;

/** A wider search radius never bypasses the demand filter. */
public record PickupOrigin(UUID actor, boolean discarded) {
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

    public boolean pursue(UUID bot, double distanceSquared, boolean wanted, boolean assignedDrop) {
        return !selfDiscard(bot) && (assignedDrop
                || wanted && (bot.equals(actor) || distanceSquared <= RADIUS * RADIUS));
    }

    public boolean canMerge(PickupOrigin other) {
        return equals(other);
    }
}
