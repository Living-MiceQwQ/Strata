package com.strata.body;

import com.dwinovo.numen.api.entity.NumenPlayer;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Strata's view of which companion belongs to whom.
 *
 * <p>It is filled from the public {@code CompanionEvent.SPAWN}/{@code REMOVE} events and
 * resolves the body through the public {@link NumenPlayer#findByUuid} — no Numen internal
 * registry is touched. Bodies are never held as references: Numen replaces the body object
 * on respawn while the companion keeps its UUID.
 */
public final class NumenBodies {

    private static final Map<UUID, UUID> COMPANION_BY_OWNER = new ConcurrentHashMap<>();

    private NumenBodies() {}

    /** Called from the spawn event; the same companion may respawn with a new body object. */
    public static void remember(NumenPlayer body) {
        UUID owner = body.getOwnerUuid();
        if (owner != null) {
            COMPANION_BY_OWNER.put(owner, body.getUUID());
        }
    }

    public static void forget(NumenPlayer body) {
        UUID owner = body.getOwnerUuid();
        if (owner != null) {
            COMPANION_BY_OWNER.remove(owner, body.getUUID());
        }
    }

    /** The companion body of {@code owner} if it is currently in this world. */
    public static Optional<NumenPlayer> ownedBy(MinecraftServer server, UUID owner) {
        UUID companion = COMPANION_BY_OWNER.get(owner);
        if (companion == null) {
            return Optional.empty();
        }
        NumenPlayer body = NumenPlayer.findByUuid(server, companion);
        if (body == null) {
            COMPANION_BY_OWNER.remove(owner, companion);
            return Optional.empty();
        }
        return Optional.of(body);
    }

    /** The companion body of the player issuing a command. */
    public static Optional<NumenPlayer> ownedBy(MinecraftServer server, ServerPlayer owner) {
        return ownedBy(server, owner.getUUID());
    }
}
