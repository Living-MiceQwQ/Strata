package com.strata.command;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskRecord;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.strata.StrataMod;
import com.strata.body.BodyFacts;
import com.strata.body.BodyPorts;
import com.strata.body.NumenBodies;
import com.strata.probe.DigProbeTaskRecord;
import com.strata.probe.ProbeTaskRecord;
import com.strata.task.StrataTasks;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;

/**
 * Operator entry points under {@code /numen strata}:
 *
 * <ul>
 *   <li>{@code probe} / {@code probe long} — dispatch the deterministic walk;</li>
 *   <li>{@code stop} — cancel the current Strata task and release the body;</li>
 *   <li>{@code facts} — read the port snapshot (keys held, digging, item use, position).</li>
 * </ul>
 *
 * <p>{@code stop} + {@code facts} together are how the Phase 2 stop semantics are checked
 * on a live body.
 */
public final class StrataCommands {

    private static final int SHORT_WALK = 3;
    private static final int LONG_WALK = 200;

    private StrataCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> probe() {
        return Commands.literal("strata")
                .then(Commands.literal("probe")
                        .executes(context -> probe(context.getSource(), SHORT_WALK))
                        .then(Commands.literal("long")
                                .executes(context -> probe(context.getSource(), LONG_WALK))))
                .then(Commands.literal("stop")
                        .executes(context -> stop(context.getSource())))
                .then(Commands.literal("dig")
                        .executes(context -> dig(context.getSource())))
                .then(Commands.literal("facts")
                        .executes(context -> facts(context.getSource())));
    }

    private static int probe(CommandSourceStack source, int distance) {
        ServerPlayer owner;
        try {
            owner = source.getPlayerOrException();
        } catch (Exception e) {
            source.sendFailure(Component.literal("[strata] this command needs a player as its source"));
            return 0;
        }
        MinecraftServer server = source.getServer();
        Optional<NumenPlayer> found = NumenBodies.ownedBy(server, owner);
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
        ServerPlayer owner;
        try {
            owner = source.getPlayerOrException();
        } catch (Exception e) {
            source.sendFailure(Component.literal("[strata] this command needs a player as its source"));
            return 0;
        }
        Optional<NumenPlayer> found = NumenBodies.ownedBy(source.getServer(), owner);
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
        StrataMod.LOG.info("[strata] command stop issued for {} task={}",
                body.getUUID(), current.get().publicId());
        source.sendSuccess(() -> Component.literal("[strata] stop requested for "
                + current.get().publicId()), false);
        return 1;
    }

    private static int dig(CommandSourceStack source) {
        ServerPlayer owner;
        try {
            owner = source.getPlayerOrException();
        } catch (Exception e) {
            source.sendFailure(Component.literal("[strata] this command needs a player as its source"));
            return 0;
        }
        Optional<NumenPlayer> found = NumenBodies.ownedBy(source.getServer(), owner);
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("[strata] no companion of yours is currently in the world"));
            return 0;
        }
        NumenPlayer body = found.get();
        BlockPos target = body.blockPosition().below();
        long deadline = body.level().getGameTime() + DigProbeTaskRecord.DEADLINE_TICKS;
        StrataTasks.dispatch(body, new DigProbeTaskRecord(deadline, target));
        StrataMod.LOG.info("[strata] command dig dispatched for {} target={}",
                body.getUUID(), target.toShortString());
        source.sendSuccess(() -> Component.literal("[strata] dig stop-probe dispatched to "
                + body.getName().getString() + " -> " + target.toShortString()), false);
        return 1;
    }

    private static int facts(CommandSourceStack source) {
        ServerPlayer owner;
        try {
            owner = source.getPlayerOrException();
        } catch (Exception e) {
            source.sendFailure(Component.literal("[strata] this command needs a player as its source"));
            return 0;
        }
        Optional<NumenPlayer> found = NumenBodies.ownedBy(source.getServer(), owner);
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
