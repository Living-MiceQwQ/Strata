package com.strata.command;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskDispatch;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.strata.StrataMod;
import com.strata.body.NumenBodies;
import com.strata.probe.ProbeTaskRecord;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;

/**
 * Operator entry point: {@code /numen strata probe}.
 *
 * <p>Dispatches one deterministic probe walk to the executing player's companion. It is
 * the manual counterpart of the automatic probe dispatched on {@code companion_spawn},
 * and it is how the Phase 1 verification re-runs the task without reconnecting.
 */
public final class StrataCommands {

    private StrataCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> probe() {
        return Commands.literal("strata")
                .then(Commands.literal("probe")
                        .executes(context -> probe(context.getSource())));
    }

    private static int probe(CommandSourceStack source) {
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
        BlockPos target = body.blockPosition().offset(3, 0, 0);
        long deadline = body.level().getGameTime() + ProbeTaskRecord.DEADLINE_TICKS;
        TaskDispatch.setTask(body, new ProbeTaskRecord(ProbeTaskRecord.TOOL_NAME, deadline, target));
        StrataMod.LOG.info("[strata] command probe dispatched for {} target={}", body.getUUID(), target.toShortString());
        source.sendSuccess(() -> Component.literal("[strata] probe task dispatched to "
                + body.getName().getString() + " -> " + target.toShortString()), false);
        return 1;
    }
}
