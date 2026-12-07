package com.strata.api;

import com.dwinovo.numen.api.sdk.ApiFunction;
import com.dwinovo.numen.api.sdk.Binder;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.api.sdk.EntityRef;
import com.dwinovo.numen.api.sdk.Example;
import com.dwinovo.numen.api.sdk.Fn;
import com.dwinovo.numen.api.sdk.Job;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import com.strata.tactics.TacticalSettings;
import com.strata.tactics.VexOrder;
import com.strata.tactics.VexOrderRecord;
import com.strata.tactics.VexOrderTask.Outcome;
import com.strata.tactics.VexTargeting;
import com.strata.task.StrataTasks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import vexbot.team.TeamManager;

import java.util.ArrayList;
import java.util.List;

/** Objectives the Numen agent can dispatch through Vex's original controllers. */
public final class StrataVexApi {

    private StrataVexApi() {}

    public static List<ApiFunction> functions() {
        var functions = new ArrayList<>(Binder.bind("strata", "vex", StrataVexApi.class));
        functions.addAll(VexTaskEntries.functions());
        return List.copyOf(functions);
    }

    public record Status(boolean enabled, boolean pvp, String team) {}

    @Fn("Check combat availability, PvP settings and team membership.")
    public static Status status(ServerCall call) {
        TeamManager.BotTeam team = TeamManager.getTeamForBot(call.her().getScoreboardName());
        return new Status(TacticalSettings.enabled(), TacticalSettings.pvpEnabled(), team == null ? "" : team.getName());
    }

    public record Attack(@Doc("A living entity from numen.scan.entities.") EntityRef target) {}

    @Fn("Fight a living entity.")
    @Example("strata.vex.attack(numen.scan.entities('hostile')[1])")
    public static Job<Outcome> attack(ServerCall call, Attack args) {
        if (!(call.entity(args.target()) instanceof LivingEntity target) || !target.isAlive()) {
            throw new ApiError(ErrorKind.NOT_FOUND, "The target is no longer a living entity", null);
        }
        if (!VexTargeting.admits(call.her(), target, true)) {
            throw new ApiError(ErrorKind.DENIED, "This target cannot be attacked", null);
        }
        return order(call, new VexOrder.Attack(target.getUUID(), target.getName().getString()), 2_400);
    }

    public record Patrol(@Doc("Name of a saved route.") String route,
                         @Doc("Maximum active seconds of patrol.") int seconds) {}

    @Fn("Patrol a saved route.")
    @Example("strata.vex.patrol('base-perimeter', 60)")
    public static Job<Outcome> patrol(ServerCall call, Patrol args) {
        int duration = ticks(args.seconds());
        return order(call, new VexOrder.Patrol(args.route(), duration), duration + 20);
    }

    public record Wander(@Doc("Exploration radius in blocks around where the agent begins.") int radius,
                         @Doc("Active seconds of exploration.") int seconds) {}

    @Fn("Explore the area around your current position.")
    @Example("strata.vex.wander(24, 30)")
    public static Job<Outcome> wander(ServerCall call, Wander args) {
        if (args.radius() < 1 || args.radius() > 128) {
            throw badArgument("radius must be between 1 and 128 blocks");
        }
        int duration = ticks(args.seconds());
        return order(call, new VexOrder.Wander(args.radius(), duration), duration + 20);
    }

    public record Upkeep(@Doc("Active seconds for upkeep.") int seconds) {}

    @Fn("Heal, mend gear, pick up loot and replenish supplies.")
    @Example("strata.vex.upkeep(30)")
    public static Job<Outcome> upkeep(ServerCall call, Upkeep args) {
        int duration = ticks(args.seconds());
        return order(call, new VexOrder.Upkeep(duration), duration + 20);
    }

    public record Skirmish(@Doc("Active seconds in free-for-all mode.") int seconds) {}

    @Fn("Loot and fight in free-for-all mode. Requires PvP.")
    @Example("strata.vex.skirmish(20)")
    public static Job<Outcome> skirmish(ServerCall call, Skirmish args) {
        if (!TacticalSettings.pvpEnabled()) {
            throw new ApiError(ErrorKind.DENIED, "Vex PvP is disabled on this server", null);
        }
        int duration = ticks(args.seconds());
        return order(call, new VexOrder.Skirmish(duration), duration + 20);
    }

    static BlockPos checkedPosition(ServerCall call, BlockPos block) {
        if (!call.her().level().isInWorldBounds(block) || !call.her().level().getWorldBorder().isWithinBounds(block)) {
            throw badArgument("position is outside this world's bounds");
        }
        return block;
    }

    private static int ticks(int seconds) {
        if (seconds < 1 || seconds > 600) {
            throw badArgument("seconds must be between 1 and 600");
        }
        return seconds * 20;
    }

    static Job<Outcome> order(ServerCall call, VexOrder order, int budget) {
        if (!TacticalSettings.enabled()) {
            throw new ApiError(ErrorKind.DENIED, "Vex execution is disabled on this server", null);
        }
        VexOrderRecord record = new VexOrderRecord(call, order, budget);
        StrataTasks.track(call.her(), record);
        return Job.of(record);
    }

    static ApiError badArgument(String message) {
        return new ApiError(ErrorKind.BAD_ARGUMENT, message, null);
    }
}
