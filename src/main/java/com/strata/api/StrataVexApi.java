package com.strata.api;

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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import vexbot.bot.ai.FollowFormation;
import vexbot.march.TeamMine;
import vexbot.team.TeamManager;

import java.util.Locale;
import java.util.Optional;

/** Objectives the Numen agent can dispatch through Vex's original controllers. */
public final class StrataVexApi {

    private StrataVexApi() {}

    public record Status(boolean enabled, boolean pvp, String team) {}

    @Fn("Check whether VexBot execution and PvP are enabled for this server.")
    public static Status status(ServerCall call) {
        TeamManager.BotTeam team = TeamManager.getTeamForBot(call.her().getScoreboardName());
        return new Status(TacticalSettings.enabled(), TacticalSettings.pvpEnabled(), team == null ? "" : team.getName());
    }

    public record Attack(@Doc("A living entity from numen.scan.entities.") EntityRef target) {}

    @Fn("Fight the selected entity with VexBot. Vex chooses equipment, movement and techniques each tick.")
    @Example("strata.vex.attack(numen.scan.entities('hostile')[1])")
    public static Job<Outcome> attack(ServerCall call, Attack args) {
        if (!(call.entity(args.target()) instanceof LivingEntity target) || !VexTargeting.admits(call.her(), target, true)) {
            throw new ApiError(ErrorKind.DENIED, "Vex cannot fight this target", null);
        }
        return order(call, new VexOrder.Attack(target.getUUID(), target.getName().getString()), 2_400);
    }

    public record Travel(@Doc("A position in the current dimension with x, y and z coordinates.") BlockPos destination) {}

    @Fn("March to coordinates in the current dimension using VexBot navigation and its obstacle handling.")
    @Example("strata.vex.travel({x = 120, y = 64, z = -35})")
    public static Job<Outcome> travel(ServerCall call, Travel args) {
        return order(call, new VexOrder.Travel(checkedPosition(call, args.destination())), 6_000);
    }

    public record Follow(@Doc("A player entity from numen.scan.entities.") EntityRef player,
                         @Doc("Active seconds of escorting.") int seconds,
                         @Doc("Use Vex's elytra follow mode when equipped.") Optional<Boolean> elytra,
                         @Doc("Optional Vex formation type, such as line or circle.") Optional<String> formation) {}

    @Fn("Escort a player with VexBot's native follow, including formation and elytra options.")
    @Example("strata.vex.follow(player, 30, {elytra = true})")
    public static Job<Outcome> follow(ServerCall call, Follow args) {
        if (!(call.entity(args.player()) instanceof ServerPlayer player)) {
            throw badArgument("Vex escort requires a player");
        }
        int duration = ticks(args.seconds());
        FollowFormation.Type formation = FollowFormation.Type.NONE;
        if (args.formation().isPresent()) {
            try {
                formation = FollowFormation.Type.valueOf(args.formation().get().strip().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException invalid) {
                throw badArgument("unknown Vex formation " + args.formation().get());
            }
        }
        return order(call, new VexOrder.Follow(player.getUUID(), args.elytra().orElse(false), formation, duration), duration + 20);
    }

    public record Patrol(@Doc("Existing route name saved through VexBot's path commands.") String route,
                         @Doc("Maximum active seconds of patrol.") int seconds) {}

    @Fn("Follow a saved VexBot path, using its waypoint order and walk mode.")
    @Example("strata.vex.patrol('base-perimeter', 60)")
    public static Job<Outcome> patrol(ServerCall call, Patrol args) {
        int duration = ticks(args.seconds());
        return order(call, new VexOrder.Patrol(args.route(), duration), duration + 20);
    }

    public record Wander(@Doc("Exploration radius in blocks around where the agent begins.") int radius,
                         @Doc("Active seconds of exploration.") int seconds) {}

    @Fn("Explore a local area with VexBot's destination selection and movement.")
    @Example("strata.vex.wander(24, 30)")
    public static Job<Outcome> wander(ServerCall call, Wander args) {
        if (args.radius() < 1 || args.radius() > 128) {
            throw badArgument("radius must be between 1 and 128 blocks");
        }
        int duration = ticks(args.seconds());
        return order(call, new VexOrder.Wander(args.radius(), duration), duration + 20);
    }

    public record Mine(@Doc("First inclusive corner of the region.") BlockPos from,
                       @Doc("Opposite inclusive corner in the same dimension.") BlockPos to) {}

    @Fn("Excavate an explicit region using VexBot's region-mining and tool selection.")
    @Example("strata.vex.mine({x = 3, y = 64, z = 4}, {x = 5, y = 65, z = 6})")
    public static Job<Outcome> mine(ServerCall call, Mine args) {
        BlockPos from = checkedPosition(call, args.from());
        BlockPos to = checkedPosition(call, args.to());
        long width = Math.abs((long) from.getX() - to.getX()) + 1;
        long height = Math.abs((long) from.getY() - to.getY()) + 1;
        long depth = Math.abs((long) from.getZ() - to.getZ()) + 1;
        if (width * height * depth > TeamMine.MAX_BLOCKS) {
            throw badArgument("the region exceeds VexBot's " + TeamMine.MAX_BLOCKS + " block limit");
        }
        return order(call, new VexOrder.Mine(from, to), 12_000);
    }

    public record Upkeep(@Doc("Active seconds to let Vex assess and replenish its combat loadout.") int seconds) {}

    @Fn("Let VexBot perform its native upkeep, including gear, healing, mending, loot and eligible restocking.")
    @Example("strata.vex.upkeep(30)")
    public static Job<Outcome> upkeep(ServerCall call, Upkeep args) {
        int duration = ticks(args.seconds());
        return order(call, new VexOrder.Upkeep(duration), duration + 20);
    }

    public record Skirmish(@Doc("Active seconds in the original Vex free-for-all mode.") int seconds) {}

    @Fn("Let this body run VexBot's autonomous loot-and-fight mode for a bounded interval. Requires PvP enabled.")
    @Example("strata.vex.skirmish(20)")
    public static Job<Outcome> skirmish(ServerCall call, Skirmish args) {
        if (!TacticalSettings.pvpEnabled()) {
            throw new ApiError(ErrorKind.DENIED, "Vex PvP is disabled on this server", null);
        }
        int duration = ticks(args.seconds());
        return order(call, new VexOrder.Skirmish(duration), duration + 20);
    }

    private static BlockPos checkedPosition(ServerCall call, BlockPos block) {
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

    private static Job<Outcome> order(ServerCall call, VexOrder order, int budget) {
        if (!TacticalSettings.enabled()) {
            throw new ApiError(ErrorKind.DENIED, "Vex execution is disabled on this server", null);
        }
        VexOrderRecord record = new VexOrderRecord(call, order, budget);
        StrataTasks.track(call.her(), record);
        return Job.of(record);
    }

    private static ApiError badArgument(String message) {
        return new ApiError(ErrorKind.BAD_ARGUMENT, message, null);
    }
}
