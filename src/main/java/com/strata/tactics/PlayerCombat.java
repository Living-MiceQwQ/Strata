package com.strata.tactics;

import com.dwinovo.numen.api.entity.CompanionRegistry;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.strata.agent.AgentAccess;
import com.strata.mixin.CommandSenderAccess;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.gamerules.GameRules;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Three-tier PvP policy with Creative/Spectator target immunity and root-owner attribution. */
public final class PlayerCombat {
    private PlayerCombat() {}

    public enum Tier {
        /** Tier A (守序善良): deny attacking any player or agent. */
        NO_PLAYERS("no_players"),
        /** Tier B (守序中立): allow attacking other human players and their agents; protect owner and same-owner agents. */
        OTHER_PLAYERS("other_players"),
        /** Tier C (混沌中立): allow attacking any survival/adventure player including owner and same-owner agents, and unrestricted BREAK. */
        ANY_PLAYER("any_player");

        private final String wire;

        Tier(String wire) {
            this.wire = wire;
        }

        public String wire() {
            return wire;
        }

        public static Tier parse(String raw) {
            if (raw == null) return null;
            return switch (raw.trim().toLowerCase(Locale.ROOT)) {
                case "no_players", "a", "none" -> NO_PLAYERS;
                case "other_players", "b", "others" -> OTHER_PLAYERS;
                case "any_player", "c", "all", "any" -> ANY_PLAYER;
                default -> null;
            };
        }
    }

    // Navigation workers can read this world's immutable tier snapshot without touching SavedData storage.
    private static volatile CombatPolicy world;

    public static void start(MinecraftServer server) {
        world = server.overworld().getDataStorage().computeIfAbsent(CombatPolicy.TYPE);
    }

    public static void stop() {
        world = null;
    }

    public static boolean pvp(ServerLevel level) {
        return level.getGameRules().get(GameRules.PVP);
    }

    public static Tier tier(UUID body) {
        var policy = world;
        return policy == null ? Tier.NO_PLAYERS : policy.tier(body);
    }

    public static boolean unrestrictedBreak(UUID body) {
        return tier(body) == Tier.ANY_PLAYER;
    }

    public static Tier ceiling(UUID body) {
        UUID parent = AgentAccess.parentOf(body);
        return parent == null ? Tier.ANY_PLAYER : tier(parent);
    }

    /** Called on the server thread after the caller has verified ownership or a direct parent link. */
    public static boolean setTier(UUID body, Tier tier) {
        return world != null && world.set(body, tier, AgentAccess::parentOf);
    }

    /** Resolve the root human owner of a player or nested agent/subagent. */
    public static UUID rootOwner(ServerPlayer target) {
        if (!(target instanceof NumenPlayer companion)) {
            return target.getUUID();
        }
        UUID direct = companion.getOwnerUuid();
        if (direct != null) return direct;
        var server = target.level().getServer();
        Set<UUID> seen = new HashSet<>();
        UUID current = companion.getUUID();
        while (current != null && seen.add(current)) {
            UUID parentId = AgentAccess.parentOf(current);
            if (parentId == null) break;
            if (server.getPlayerList().getPlayer(parentId) instanceof NumenPlayer parent && parent.getOwnerUuid() != null) {
                return parent.getOwnerUuid();
            }
            current = parentId;
        }
        return null;
    }

    public static String evaluateTier(UUID attackerBody, UUID attackerOwner, UUID targetId, UUID targetRootOwner,
                                      boolean targetCreativeOrSpectator, boolean serverPvp, boolean canHarmPlayer,
                                      Tier tier) {
        if (attackerBody != null && attackerBody.equals(targetId)) {
            return "Cannot target yourself";
        }
        if (targetCreativeOrSpectator) {
            return "Cannot attack a creative or spectator player";
        }
        if (!serverPvp) {
            return "Server PvP is disabled";
        }
        if (!canHarmPlayer) {
            return "Server team rules prevent this attack";
        }
        return switch (tier == null ? Tier.NO_PLAYERS : tier) {
            case NO_PLAYERS -> "PvP tier is no_players: player attacks are disabled. Owner can use /numen strata pvp <agent> <tier>.";
            case OTHER_PLAYERS -> attackerOwner != null && attackerOwner.equals(targetRootOwner)
                    ? "PvP tier is other_players: cannot attack owner or same-owner agents. Owner can use /numen strata pvp <agent> <tier>."
                    : null;
            case ANY_PLAYER -> null;
        };
    }

    public static String denial(UUID body, UUID owner, ServerPlayer target) {
        if (body.equals(target.getUUID())) return "Cannot target yourself";
        if (target.isCreative() || target.isSpectator()) return "Cannot attack a creative or spectator player";
        var level = target.level();
        if (!level.getServer().isSameThread()) return "Player attacks require live server checks";
        if (!pvp(level)) return "Server PvP is disabled";
        var attacker = level.getServer().getPlayerList().getPlayer(body);
        if (attacker == null || attacker.level() != level) return "Attacker offline or in a different dimension";
        return evaluateTier(body, owner, target.getUUID(), rootOwner(target),
                false, true, attacker.canHarmPlayer(target), tier(body));
    }

    private static boolean isHumanOwnerSource(CommandSourceStack source) {
        var player = source.getPlayer();
        return player != null && !(player instanceof NumenPlayer)
                && ((CommandSenderAccess) (Object) source).strata$sender() == player.commandSource();
    }

    public static LiteralArgumentBuilder<CommandSourceStack> pvpCommand() {
        var agent = Commands.argument("agent", StringArgumentType.word()).suggests((ctx, builder) -> {
            var source = ctx.getSource();
            var owned = CompanionRegistry.get(source.getServer()).ownedBy(source.getPlayerOrException().getUUID());
            return net.minecraft.commands.SharedSuggestionProvider.suggest(
                    owned.stream().map(row -> row.getValue().name()), builder);
        });
        for (String mode : List.of("no_players", "other_players", "any_player", "status")) {
            agent.then(Commands.literal(mode).executes(ctx -> {
                var source = ctx.getSource();
                var owner = source.getPlayerOrException();
                var name = StringArgumentType.getString(ctx, "agent");
                var row = CompanionRegistry.get(source.getServer()).ownedBy(owner.getUUID()).stream()
                        .filter(entry -> entry.getValue().name().equalsIgnoreCase(name)).findFirst();
                if (row.isEmpty()) {
                    source.sendFailure(Component.literal("Expected one of your own Numen companions."));
                    return 0;
                }
                var id = row.get().getKey();
                if (!mode.equals("status") && !setTier(id, Tier.parse(mode))) {
                    source.sendFailure(Component.literal("Parent tier limit: " + ceiling(id).wire()));
                    return 0;
                }
                source.sendSuccess(() -> Component.literal("[Strata] " + name + " pvp tier=" + tier(id).wire()
                        + " | max=" + ceiling(id).wire() + " | PvP=" + pvp(source.getLevel())
                        + (tier(id) == Tier.ANY_PLAYER ? " | unrestricted block breaking" : "")), false);
                return 1;
            }));
        }
        return Commands.literal("pvp").requires(PlayerCombat::isHumanOwnerSource).then(agent);
    }
}
