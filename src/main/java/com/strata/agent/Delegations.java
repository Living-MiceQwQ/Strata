package com.strata.agent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Only permission queries can arrive off the server thread. Links form a forest per human owner. */
final class Delegations {
    private record Principal(UUID owner, UUID body, boolean attached) {}
    private final Map<UUID, UUID> admins = new ConcurrentHashMap<>();
    private final Map<UUID, Principal> parents = new ConcurrentHashMap<>();

    void grant(UUID owner, UUID bot) {
        admins.put(bot, owner);
    }

    boolean enabled(UUID owner, UUID bot) {
        return owner != null && bot != null && owner.equals(admins.get(bot));
    }

    void revoke(UUID bot) {
        admins.remove(bot);
        parents.values().removeIf(parent -> parent.attached() && parent.body().equals(bot));
    }

    UUID parent(UUID child) {
        Principal link = parents.get(child);
        return link == null ? null : link.body();
    }

    boolean link(UUID owner, UUID bot, UUID childOwner, UUID child) {
        return enabled(owner, bot) && connect(owner, bot, childOwner, child, true);
    }

    // Only the successful fresh-summon callback uses this path. Existing bodies require explicit attach.
    boolean born(UUID owner, UUID bot, UUID childOwner, UUID child) {
        return connect(owner, bot, childOwner, child, false);
    }

    private boolean connect(UUID owner, UUID bot, UUID childOwner, UUID child, boolean attached) {
        if (owner == null || !owner.equals(childOwner) || child == null || bot == null) return false;
        for (UUID ancestor = bot; ancestor != null; ancestor = parent(ancestor)) {
            if (ancestor.equals(child)) return false;
        }
        var principal = new Principal(owner, bot, attached);
        var existing = parents.putIfAbsent(child, principal);
        return existing == null || existing.equals(principal);
    }

    boolean controls(UUID owner, UUID bot, UUID childOwner, UUID child) {
        var link = parents.get(child);
        return link != null && link.body().equals(bot) && link.owner().equals(owner) && owner.equals(childOwner)
                && (!link.attached() || enabled(owner, bot));
    }

    boolean unlink(UUID bot, UUID child) {
        return bot.equals(parent(child)) && parents.remove(child) != null;
    }

    void clear() {
        admins.clear();
        parents.clear();
    }
}
