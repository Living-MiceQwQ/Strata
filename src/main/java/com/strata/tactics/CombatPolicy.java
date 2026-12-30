package com.strata.tactics;

import com.mojang.serialization.Codec;
import com.strata.tactics.PlayerCombat.Tier;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/** One world, one entry per companion. Only the server thread publishes changes. */
final class CombatPolicy extends SavedData {
    private static final Codec<Tier> TIER = Codec.STRING.xmap(
            name -> java.util.Objects.requireNonNullElse(Tier.parse(name), Tier.NO_PLAYERS), Tier::wire);
    static final Codec<CombatPolicy> CODEC = Codec.unboundedMap(UUIDUtil.STRING_CODEC, TIER)
            .fieldOf("agents").codec().xmap(entries -> {
                var policy = new CombatPolicy();
                policy.agents = Map.copyOf(entries);
                return policy;
            }, policy -> policy.agents);
    static final SavedDataType<CombatPolicy> TYPE =
            new SavedDataType<>("strata_agent_combat", CombatPolicy::new, CODEC, null);

    private volatile Map<UUID, Tier> agents = Map.of();

    Tier tier(UUID body) {
        return body == null ? Tier.NO_PLAYERS : agents.getOrDefault(body, Tier.NO_PLAYERS);
    }

    boolean set(UUID body, Tier requested, Function<UUID, UUID> parentOf) {
        if (body == null || requested == null) return false;
        UUID parent = parentOf.apply(body);
        if (parent != null && requested.compareTo(tier(parent)) > 0) return false;
        if (tier(body) == requested) return true;
        var next = new HashMap<>(agents);
        // Publish the entire downgrade together, including dormant linked descendants.
        if (requested.compareTo(tier(body)) < 0) {
            next.replaceAll((id, old) -> {
                if (old.compareTo(requested) <= 0) return old;
                for (UUID p = parentOf.apply(id); p != null; p = parentOf.apply(p)) {
                    if (body.equals(p)) return requested;
                }
                return old;
            });
        }
        next.put(body, requested);
        next.values().removeIf(t -> t == Tier.NO_PLAYERS);
        agents = Map.copyOf(next);
        setDirty();
        return true;
    }
}
