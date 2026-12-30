package com.strata.command;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.platform.Services;
import com.dwinovo.numen.api.task.TaskRecord;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.strata.StrataMod;
import com.strata.body.BodyFacts;
import com.strata.body.BodyPort;
import com.strata.body.BodyPorts;
import com.strata.body.NumenBodies;
import com.strata.probe.DigProbeTaskRecord;
import com.strata.probe.ProbeTaskRecord;
import com.strata.probe.UseProbeTaskRecord;
import com.strata.survival.SurvivalPlans;
import com.strata.tactics.TacticalSettings;
import com.strata.tactics.VexOrderRecord;
import com.strata.task.StrataTasks;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import vexbot.SettingsPersistence;
import vexbot.team.TeamManager;

import java.util.List;
import java.util.Optional;

/**
 * Operator entry points under {@code /numen strata}: probe, stop, dig, use, release, facts.
 */
public final class StrataCommands {

    private static final int SHORT_WALK = 3;
    private static final int LONG_WALK = 200;

    private StrataCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> probe() {
        return Commands.literal("strata")
                .then(com.strata.agent.AgentAccess.command())
                .then(com.strata.tactics.PlayerCombat.pvpCommand())
                .then(Commands.literal("probe")
                        .executes(context -> probe(context.getSource(), SHORT_WALK))
                        .then(Commands.literal("long")
                                .executes(context -> probe(context.getSource(), LONG_WALK))))
                .then(Commands.literal("stop")
                        .executes(context -> stop(context.getSource())))
                .then(Commands.literal("dig")
                        .executes(context -> dig(context.getSource())))
                .then(Commands.literal("use")
                        .executes(context -> use(context.getSource())))
                .then(Commands.literal("release")
                        .executes(context -> release(context.getSource())))
                .then(Commands.literal("facts")
                        .executes(context -> facts(context.getSource())))
                .then(Commands.literal("survival")
                        .requires(source -> Services.permissions().isGameMaster(source))
                        .then(Commands.literal("status").executes(context -> survivalStatus(context.getSource()))))
                .then(Commands.literal("vex")
                        .requires(source -> Services.permissions().isGameMaster(source))
                        .then(Commands.literal("status").executes(context -> vexStatus(context.getSource())))
                        .then(Commands.literal("skirmish")
                                .then(Commands.argument("seconds", IntegerArgumentType.integer(1, 600))
                                        .executes(context -> skirmish(context.getSource(),
                                                IntegerArgumentType.getInteger(context, "seconds")))))
                        .then(Commands.literal("team")
                                .then(Commands.literal("leave").executes(context -> team(context.getSource(), null)))
                                .then(Commands.argument("name", StringArgumentType.word())
                                        .suggests((context, builder) -> net.minecraft.commands.SharedSuggestionProvider
                                                .suggest(TeamManager.teamNames(), builder))
                                        .executes(context -> team(context.getSource(), StringArgumentType.getString(context, "name"))))));
    }

    private static Optional<NumenPlayer> body(CommandSourceStack source) {
        try {
            ServerPlayer owner = source.getPlayerOrException();
            return NumenBodies.ownedBy(source.getServer(), owner);
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    private static int vexStatus(CommandSourceStack source) {
        TeamManager.BotTeam team = body(source)
                .map(companion -> TeamManager.getTeamForBot(companion.getScoreboardName())).orElse(null);
        source.sendSuccess(() -> Component.literal("[strata] tactics=" + TacticalSettings.enabled()
                + " pvp=" + com.strata.tactics.PlayerCombat.pvp(source.getLevel()) + " team=" + (team == null ? "none" : team.getName())), false);
        return 1;
    }

    private static int skirmish(CommandSourceStack source, int seconds) {
        if (!com.strata.tactics.PlayerCombat.pvp(source.getLevel())) {
            source.sendFailure(Component.literal("[strata] PvP is disabled on this server"));
            return 0;
        }
        Optional<NumenPlayer> found = body(source);
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("[strata] no companion of yours is currently in the world"));
            return 0;
        }
        NumenPlayer companion = found.get();
        StrataTasks.dispatch(companion, VexOrderRecord.skirmish(companion, seconds));
        source.sendSuccess(() -> Component.literal("[strata] skirmish dispatched to "
                + companion.getScoreboardName() + " for " + seconds + " seconds"), false);
        return 1;
    }

    private static int survivalStatus(CommandSourceStack source) {
        SurvivalPlans.Snapshot plan = body(source).map(companion -> SurvivalPlans.current(companion.getUUID())).orElse(null);
        source.sendSuccess(() -> Component.literal("[strata] survival=" + SurvivalPlans.enabled()
                + (plan == null ? " stage=IDLE deaths=0" : " stage=" + plan.stage() + " deaths=" + plan.deaths()
                + " lastDeath=" + (plan.lastDeath() == null ? "none" : plan.lastDeath().toShortString())
                + " recovering=" + plan.recovering())), false);
        return 1;
    }

    private static int team(CommandSourceStack source, String name) {
        Optional<NumenPlayer> found = body(source);
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("[strata] no companion of yours is currently in the world"));
            return 0;
        }
        TeamManager.BotTeam team = name == null ? null : TeamManager.get(name);
        if (name != null && team == null) {
            source.sendFailure(Component.literal("[strata] no VexBot team named " + name));
            return 0;
        }
        String companion = found.get().getScoreboardName();
        if (team == null) {
            TeamManager.removeBotFromAllTeams(companion);
        } else {
            TeamManager.addBotsToTeam(team.getName(), List.of(companion));
        }
        SettingsPersistence.save(source.getServer());
        source.sendSuccess(() -> Component.literal(team == null ? "[strata] left VexBot teams"
                : "[strata] joined VexBot team " + team.getName()), false);
        return 1;
    }

    private static int probe(CommandSourceStack source, int distance) {
        Optional<NumenPlayer> found = body(source);
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("[strata] no companion of yours is currently in the world"));
            return 0;
        }
        NumenPlayer body = found.get();
        BlockPos target = body.blockPosition().offset(distance, 0, 0);
        long deadline = body.level().getGameTime() + (distance > 50 ? 20 * 60 * 5 : ProbeTaskRecord.DEADLINE_TICKS);
        StrataTasks.dispatch(body, new ProbeTaskRecord(ProbeTaskRecord.TOOL_NAME, deadline, target));
        StrataMod.LOG.info("[strata] command probe dispatched for {} distance={} target={}",
                body.getUUID(), distance, target.toShortString());
        source.sendSuccess(() -> Component.literal("[strata] probe task dispatched to "
                + body.getName().getString() + " -> " + target.toShortString()), false);
        return 1;
    }

    private static int stop(CommandSourceStack source) {
        Optional<NumenPlayer> found = body(source);
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("[strata] no companion of yours is currently in the world"));
            return 0;
        }
        NumenPlayer body = found.get();
        Optional<TaskRecord<?>> current = StrataTasks.current(body.getUUID());
        if (current.isEmpty()) {
            source.sendFailure(Component.literal("[strata] no Strata task is running"));
            return 0;
        }
        current.get().stop(TaskRecord.StopCause.COMMAND);
        StrataMod.LOG.info("[strata] command stop issued for {} task={}", body.getUUID(), current.get().publicId());
        source.sendSuccess(() -> Component.literal("[strata] stop requested for " + current.get().publicId()), false);
        return 1;
    }

    private static int dig(CommandSourceStack source) {
        Optional<NumenPlayer> found = body(source);
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("[strata] no companion of yours is currently in the world"));
            return 0;
        }
        NumenPlayer body = found.get();
        BlockPos target = body.blockPosition().below();
        long deadline = body.level().getGameTime() + DigProbeTaskRecord.DEADLINE_TICKS;
        StrataTasks.dispatch(body, new DigProbeTaskRecord(deadline, target));
        StrataMod.LOG.info("[strata] command dig dispatched for {} target={}", body.getUUID(), target.toShortString());
        source.sendSuccess(() -> Component.literal("[strata] dig stop-probe dispatched to "
                + body.getName().getString() + " -> " + target.toShortString()), false);
        return 1;
    }

    private static int use(CommandSourceStack source) {
        Optional<NumenPlayer> found = body(source);
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("[strata] no companion of yours is currently in the world"));
            return 0;
        }
        NumenPlayer body = found.get();
        long deadline = body.level().getGameTime() + UseProbeTaskRecord.DEADLINE_TICKS;
        StrataTasks.dispatch(body, new UseProbeTaskRecord(deadline));
        String line = "[strata] use task dispatched to " + body.getName().getString();
        StrataMod.LOG.info("{} uuid={}", line, body.getUUID());
        source.sendSuccess(() -> Component.literal(line), false);
        return 1;
    }

    private static int release(CommandSourceStack source) {
        Optional<NumenPlayer> found = body(source);
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("[strata] no companion of yours is currently in the world"));
            return 0;
        }
        BodyPort port = BodyPorts.of(found.get());
        port.stopAll();
        BodyFacts facts = port.facts();
        String line = "[strata] released keys=" + facts.heldKeys() + " digging=" + facts.digging()
                + " usingItem=" + facts.usingItem();
        StrataMod.LOG.info(line);
        source.sendSuccess(() -> Component.literal(line), false);
        return 1;
    }

    private static int facts(CommandSourceStack source) {
        Optional<NumenPlayer> found = body(source);
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("[strata] no companion of yours is currently in the world"));
            return 0;
        }
        BodyFacts facts = BodyPorts.of(found.get()).facts();
        String line = "[strata] facts pos=" + facts.blockPos().toShortString()
                + " keys=" + facts.heldKeys()
                + " digging=" + facts.digging()
                + " usingItem=" + facts.usingItem()
                + " main=" + facts.mainHandItem()
                + " health=" + facts.health()
                + " food=" + facts.foodLevel();
        StrataMod.LOG.info(line);
        source.sendSuccess(() -> Component.literal(line), false);
        return 1;
    }
}
