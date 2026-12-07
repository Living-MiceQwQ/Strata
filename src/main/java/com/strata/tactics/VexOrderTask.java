package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskResult;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.script.ErrorKind;
import com.strata.body.BodyAction;
import com.strata.mixin.VexHealingAccess;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import vexbot.bot.BotManager;
import vexbot.bot.ai.FollowFormation;
import vexbot.bot.ai.HealingController;
import vexbot.march.TeamMarch;
import vexbot.march.TeamMine;
import vexbot.path.BotPath;
import vexbot.path.PathManager;
import vexbot.path.PathWalker;
import vexbot.wander.WanderAreas;

/** Supplies objectives and completion to Numen while Vex carries out each tick. */
public final class VexOrderTask implements Task {

    public record Outcome(double x, double y, double z, int ticks, int mined) {}

    private static final class ActiveOrder {
        private VexOrderTask task;
    }

    private final NumenPlayer body;
    private final VexOrderRecord record;
    private final VexDriver vex;
    private final String name;
    private final MinecraftServer server;
    private final String dimension;
    private TeamMarch.March march;
    private TeamMine.Job mining;
    private WanderAreas.Area area;
    private LivingEntity opponent;
    private HealingController retreat;
    private boolean following;
    private boolean patrolling;
    private Boolean previousFfa;
    private String message;
    private ErrorKind error;
    private int ticks;

    public VexOrderTask(NumenPlayer body, VexOrderRecord record) {
        this.body = body;
        this.record = record;
        this.vex = new VexDriver(body);
        this.name = body.getScoreboardName();
        this.server = body.level().getServer();
        this.dimension = dimension(body);
    }

    @Override
    public void start(NumenPlayer companion) {
        active(companion).task = this;
    }

    @Override
    public TaskState tick(NumenPlayer companion) {
        if (!TacticalSettings.enabled()) {
            return fail(ErrorKind.FAILED, "Vex execution is disabled on this server");
        }
        if (!dimension.equals(dimension(body))) {
            return fail(ErrorKind.INTERRUPTED, "The agent changed dimensions during a Vex order");
        }
        ticks++;
        return switch (record.order()) {
            case VexOrder.Attack attack -> fight(attack);
            case VexOrder.Travel travel -> travel(travel);
            case VexOrder.Follow follow -> follow(follow);
            case VexOrder.Retreat retreat -> retreat(retreat);
            case VexOrder.Patrol patrol -> patrol(patrol);
            case VexOrder.Wander wander -> wander(wander);
            case VexOrder.Mine mine -> mine(mine);
            case VexOrder.Upkeep upkeep -> timed(vex.tick(null), upkeep.duration(), "Vex upkeep completed");
            case VexOrder.Skirmish skirmish -> skirmish(skirmish);
        };
    }

    private TaskState fight(VexOrder.Attack order) {
        if (opponent != null && opponent.isDeadOrDying()) {
            return done("Defeated " + order.name());
        }
        if (!(body.level().getEntity(order.target()) instanceof LivingEntity target)) {
            return fail(ErrorKind.NOT_FOUND, "Lost " + order.name());
        }
        if (!VexTargeting.admits(body, target, true)) {
            return target.isDeadOrDying() ? done("Defeated " + order.name())
                    : fail(ErrorKind.DENIED, "Vex cannot fight " + order.name());
        }
        opponent = target;
        record.engage(target);
        BodyAction action = vex.tick(target);
        return opponent.isDeadOrDying() ? done("Defeated " + order.name()) : check(action);
    }

    private TaskState travel(VexOrder.Travel order) {
        Vec3 destination = Vec3.atBottomCenterOf(order.destination());
        if (order.distance() > 0 && body.position().distanceToSqr(destination) <= order.distance() * order.distance()) {
            return done("Reached within " + order.distance() + " blocks of " + order.destination().toShortString());
        }
        if (march == null) {
            march = TeamMarch.startSolo(name, TeamMarch.Destination.at(destination),
                    dimension, TeamMarch.Arrival.hold());
        }
        BodyAction action = vex.run(null,
                () -> TeamMarch.tick(body, server, vex.nativeActions().strata$pathFollower()::chase));
        return march.arrived && !action.refused() ? done("Reached " + order.destination().toShortString()) : check(action);
    }

    private TaskState follow(VexOrder.Follow order) {
        ServerPlayer leader = server.getPlayerList().getPlayer(order.player());
        if (leader == null || leader.level() != body.level() || !leader.isAlive()) {
            pauseFollow();
            return order.owner() ? finishFollowAt(order.duration())
                    : fail(ErrorKind.NOT_FOUND, "The Vex follow target left this dimension");
        }
        if (!order.elytra() && order.formation() == FollowFormation.Type.NONE
                && body.distanceToSqr(leader) <= order.distance() * order.distance()) {
            pauseFollow();
            return finishFollowAt(order.duration());
        }
        BodyAction action = vex.tickOrders(() -> {
            if (!following) {
                BotManager.setFollowTarget(name, leader.getScoreboardName(), order.formation(), order.distance(), order.elytra());
                following = true;
            }
        });
        return timed(action, order.duration(), "Vex escort completed");
    }

    private void pauseFollow() {
        if (following) {
            vex.stop();
            BotManager.clearFollowTarget(name);
            following = false;
        }
    }

    private TaskState finishFollowAt(int duration) {
        return ticks >= duration ? done("Vex escort completed") : TaskState.RUNNING;
    }

    private TaskState retreat(VexOrder.Retreat order) {
        if (body.position().distanceToSqr(order.origin()) >= order.distance() * order.distance()) {
            return done("Retreated " + order.distance() + " blocks from the threat's position");
        }
        if (!(body.level().getEntity(order.target()) instanceof LivingEntity threat) || !threat.isAlive()) {
            return fail(ErrorKind.NOT_FOUND, "The Vex retreat target is gone");
        }
        if (retreat == null) {
            retreat = new HealingController(body, server);
        }
        return check(vex.run(null, () -> ((VexHealingAccess) (Object) retreat).strata$fleeFrom(threat)));
    }

    private TaskState patrol(VexOrder.Patrol order) {
        BotPath path = PathManager.get(order.path());
        if (path == null || path.size() == 0 || !dimension.equals(path.dimension)) {
            return fail(ErrorKind.NOT_FOUND, "No usable Vex route named " + order.path() + " in this dimension");
        }
        if (!patrolling) {
            PathWalker.assign(name, path.name, 0);
            patrolling = true;
        }
        BodyAction action = vex.run(null,
                () -> PathWalker.tick(body, server, vex.nativeActions().strata$pathFollower()::chase));
        return !PathWalker.isWalking(name) && !action.refused() ? done("Finished route " + path.name)
                : timed(action, order.duration(), "Vex patrol completed");
    }

    private TaskState wander(VexOrder.Wander order) {
        if (area == null) {
            area = new WanderAreas.Area(dimension, body.getX(), body.getY(), body.getZ(), order.radius());
        }
        BodyAction action = vex.run(null, area, () -> vex.nativeActions().strata$wander()
                .tick(vex.nativeActions().strata$pathFollower()::chase));
        return timed(action, order.duration(), "Vex exploration completed");
    }

    private TaskState mine(VexOrder.Mine order) {
        if (mining == null) {
            mining = TeamMine.start("strata-" + body.getUUID(), body.level(), order.from(), order.to(), body.getOwnerUuid());
        }
        BodyAction action = vex.run(mining, null,
                () -> TeamMine.tick(body, server, vex.nativeActions().strata$pathFollower()::chase));
        return TeamMine.get(mining.teamName) == null && !action.refused()
                ? done("Mined " + mining.mined + " blocks with Vex") : check(action);
    }

    private TaskState skirmish(VexOrder.Skirmish order) {
        if (!TacticalSettings.pvpEnabled()) {
            return fail(ErrorKind.DENIED, "Vex PvP is disabled on this server");
        }
        BodyAction action = vex.tickOrders(() -> {
            if (previousFfa == null) {
                previousFfa = BotManager.isInFfaLootMode(name);
                BotManager.setFfaLootMode(name, true);
            }
        });
        return timed(action, order.duration(), "Vex skirmish completed");
    }

    private TaskState timed(BodyAction action, int duration, String completion) {
        return ticks >= duration && !action.refused() ? done(completion) : check(action);
    }

    private TaskState check(BodyAction action) {
        if (!action.refused()) {
            return TaskState.RUNNING;
        }
        ErrorKind kind = switch (action.status()) {
            case DENIED -> ErrorKind.DENIED;
            case NEEDS_CONSENT -> ErrorKind.NEEDS_CONSENT;
            default -> ErrorKind.FAILED;
        };
        return fail(kind, action.detail());
    }

    private TaskState done(String detail) {
        message = detail;
        return TaskState.SUCCESS;
    }

    private TaskState fail(ErrorKind kind, String detail) {
        error = kind;
        message = detail;
        return TaskState.FAILED;
    }

    @Override
    public void stop(NumenPlayer companion, StopReason why) {
        vex.stop();
        if (march != null) {
            if (TeamMarch.getSolo(name) == march) {
                TeamMarch.stopSolo(name);
            }
            march = null;
        }
        if (following) {
            BotManager.clearFollowTarget(name);
            following = false;
        }
        retreat = null;
        if (previousFfa != null) {
            BotManager.setFfaLootMode(name, previousFfa);
            previousFfa = null;
        }
        if (why != StopReason.PREEMPTED) {
            if (patrolling) {
                PathWalker.clear(name);
                patrolling = false;
            }
            if (mining != null && TeamMine.get(mining.teamName) == mining) {
                TeamMine.stop(mining.teamName);
            }
            if (active(body).task == this) {
                active(body).task = null;
            }
        }
    }

    @Override
    public TaskResult result(TaskState terminal) {
        Outcome outcome = new Outcome(body.getX(), body.getY(), body.getZ(), ticks, mining == null ? 0 : mining.mined);
        stop(body, StopReason.REPLACED);
        return switch (terminal) {
            case SUCCESS -> TaskResult.ok(message, outcome);
            case TIMEOUT -> TaskResult.timeout(name() + " timed out", outcome);
            case CANCELLED -> TaskResult.cancelled(name() + " stopped", outcome);
            default -> TaskResult.fail(error == null ? ErrorKind.FAILED : error,
                    message == null ? name() + " failed" : message, null, outcome);
        };
    }

    @Override
    public String name() {
        return record.getToolName();
    }

    public static void releaseBody(NumenPlayer body) {
        VexOrderTask task = active(body).task;
        if (task != null) {
            task.stop(body, StopReason.BODY_GONE);
        }
    }

    private static ActiveOrder active(NumenPlayer body) {
        return body.state(ActiveOrder.class, ActiveOrder::new);
    }

    private static String dimension(NumenPlayer body) {
        return body.level().dimension().identifier().toString();
    }
}
