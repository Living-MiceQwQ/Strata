package com.strata.agent;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.platform.Services;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.strata.tactics.PlayerCombat;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.util.UUID;

/** Session-only OP 4 grants. Ownership, quotas and the stored Numen policy stay unchanged. */
public final class AgentAccess {
    private static final Delegations session = new Delegations();

    private AgentAccess() {}

    public static boolean enabled(NumenPlayer bot) {
        return enabled(bot.getOwnerUuid(), bot.getUUID());
    }

    public static boolean enabled(UUID owner, UUID body) {
        return session.enabled(owner, body);
    }

    public static boolean born(NumenPlayer parent, NumenPlayer child) {
        return session.born(parent.getOwnerUuid(), parent.getUUID(), child.getOwnerUuid(), child.getUUID());
    }

    public static UUID parentOf(UUID child) { return session.parent(child); }

    public static boolean link(NumenPlayer parent, NumenPlayer child) {
        if (!session.link(parent.getOwnerUuid(), parent.getUUID(), child.getOwnerUuid(), child.getUUID())) return false;
        var id = child.getUUID();
        var limit = PlayerCombat.ceiling(id);
        if (PlayerCombat.tier(id).compareTo(limit) > 0) PlayerCombat.setTier(id, limit);
        return true;
    }

    public static boolean controls(NumenPlayer parent, NumenPlayer child) {
        return (!enabled(child) || enabled(parent))
                && session.controls(parent.getOwnerUuid(), parent.getUUID(), child.getOwnerUuid(), child.getUUID());
    }

    public static boolean controls(NumenPlayer parent, UUID child) {
        return (!enabled(parent.getOwnerUuid(), child) || enabled(parent))
                && session.controls(parent.getOwnerUuid(), parent.getUUID(), parent.getOwnerUuid(), child);
    }

    public static UUID parentOf(NumenPlayer child) {
        return session.parent(child.getUUID());
    }

    public static void clear() {
        session.clear();
        com.strata.api.SubagentApi.clear();
        Abilities.clear();
    }

    public static void setAdmin(NumenPlayer bot, boolean enabled) {
        if (enabled) session.grant(bot.getOwnerUuid(), bot.getUUID());
        else session.revoke(bot.getUUID());
        Abilities.refresh(bot);
    }

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        var target = Commands.argument("bot", StringArgumentType.word())
                .suggests((ctx, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                        ctx.getSource().getServer().getPlayerList().getPlayers().stream()
                                .filter(NumenPlayer.class::isInstance).map(p -> p.getScoreboardName()), builder));
        for (String mode : new String[]{"on", "off", "status"}) {
            target.then(Commands.literal(mode).executes(ctx -> {
                var source = ctx.getSource();
                var player = source.getServer().getPlayerList().getPlayerByName(StringArgumentType.getString(ctx, "bot"));
                if (!(player instanceof NumenPlayer bot)) {
                    source.sendFailure(Component.literal("Expected an online Numen companion."));
                    return 0;
                }
                if (!mode.equals("status")) setAdmin(bot, mode.equals("on"));
                source.sendSuccess(() -> Component.literal("Strata admin " + bot.getScoreboardName()
                        + (enabled(bot) ? " ON (OP 4, player combat checks apply)" : " OFF (Numen defaults)")), true);
                return 1;
            }));
        }
        for (String action : new String[]{"attach", "detach"}) {
            target.then(Commands.literal(action).then(Commands.argument("child", StringArgumentType.word())
                    .executes(ctx -> {
                        var source = ctx.getSource();
                        var players = source.getServer().getPlayerList();
                        if (!(players.getPlayerByName(StringArgumentType.getString(ctx, "bot")) instanceof NumenPlayer parent)
                                || !(players.getPlayerByName(StringArgumentType.getString(ctx, "child")) instanceof NumenPlayer child)
                                || !(action.equals("attach") ? link(parent, child)
                                    : session.unlink(parent.getUUID(), child.getUUID()))) {
                            source.sendFailure(Component.literal("Check online names, admin grant, shared owner and existing parent links."));
                            return 0;
                        }
                        Abilities.refresh(child);
                        source.sendSuccess(() -> Component.literal(parent.getScoreboardName() + " " + action
                                + " " + child.getScoreboardName()), true);
                        return 1;
                    })));
        }
        return Commands.literal("admin").requires(source -> {
            if (!Services.permissions().isAdmin(source)) return false;
            var sender = ((com.strata.mixin.CommandSenderAccess) (Object) source).strata$sender();
            var player = source.getPlayer();
            // 1.21.11 keeps a dedicated CommandSource on each player. An "execute as"
            // changes the entity, but must not turn a companion's sender into the owner's.
            if (player instanceof NumenPlayer bot) {
                // mc.run substitutes its own output sink only while this bot executes the command.
                return enabled(bot) && (sender == bot.commandSource()
                        || ((com.strata.mixin.FakeClientAccess) (Object) bot.fakeClient()).strata$commandOutput() != null);
            }
            if (player != null) return sender == player.commandSource();
            return source.getEntity() == null && sender == source.getServer();
        }).then(target);
    }
}
