package com.strata.api;

import com.dwinovo.numen.api.sdk.EntityLabel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.util.UUID;

/** Unified entity/player identifier resolver accepting kind@hex, player names, or UUIDs. */
public final class TargetLookup {
    private TargetLookup() {}

    public static Entity resolveEntity(ServerLevel level, String spec) {
        if (level == null || spec == null || spec.isBlank()) return null;
        String trimmed = spec.strip();
        if (EntityLabel.valid(trimmed)) {
            var match = EntityLabel.find(level, trimmed);
            return match instanceof EntityLabel.Match.Found<Entity> found ? found.entity() : null;
        }
        ServerPlayer player = level.getServer().getPlayerList().getPlayerByName(trimmed);
        if (player != null && player.level() == level) {
            return player;
        }
        UUID uuid = tryUuid(trimmed);
        return uuid == null ? null : level.getEntity(uuid);
    }

    public static ServerPlayer resolvePlayer(ServerLevel level, String spec) {
        if (level == null || spec == null || spec.isBlank()) return null;
        String trimmed = spec.strip();
        if (EntityLabel.valid(trimmed)) {
            var match = EntityLabel.find(level, trimmed);
            if (match instanceof EntityLabel.Match.Found<Entity> found && found.entity() instanceof ServerPlayer sp) {
                return sp;
            }
            return null;
        }
        ServerPlayer byName = level.getServer().getPlayerList().getPlayerByName(trimmed);
        if (byName != null) return byName;
        UUID uuid = tryUuid(trimmed);
        return uuid == null ? null : level.getServer().getPlayerList().getPlayer(uuid);
    }

    public static UUID tryUuid(String raw) {
        if (raw == null || raw.length() != 36) return null;
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
