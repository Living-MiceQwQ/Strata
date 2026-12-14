package com.strata.tactics;

import com.dwinovo.numen.FailureType;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskResult;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.nav.Feet;
import com.dwinovo.numen.nav.Trip;
import com.dwinovo.numen.nav.Walking;
import com.dwinovo.numen.pathing.plan.Stance;
import com.dwinovo.numen.pathing.search.Goal;
import com.dwinovo.numen.pathing.world.Kinematics;
import com.dwinovo.numen.permission.Verdict;
import com.dwinovo.numen.script.ErrorKind;
import com.dwinovo.numen.task.base.AbstractCompanionTask;
import com.strata.StrataMod;
import com.strata.body.BodyAction;
import com.strata.mixin.VexHealingAccess;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.phys.Vec3;
import vexbot.bot.BotManager;
import vexbot.bot.ai.HealingController;

import java.util.UUID;

/** Supplies objectives and completion to Numen while Vex carries out each tick. */
public final class VexOrderTask implements Task {

    public record Outcome(double x, double y, double z, int ticks, int mined) {}

    private static final int RETREAT_STALL_TICKS = 40;
    private static final double RETREAT_PROGRESS = 0.25;

    private static final class ActiveOrder {
        private VexOrderTask task;
    }

    private final NumenPlayer body;
    private final VexOrderRecord record;
    private final VexDriver vex;
    private final String name;
    private final MinecraftServer server;
    private final String dimension;
    private LivingEntity opponent;
    private EndCrystal crystal;
    private CrystalAttack crystalAttack;
    private HealingController retreat;
    private RetreatRoute retreatRoute;
    private double bestRetreatDistance = Double.NEGATIVE_INFINITY;
    private int stalledRetreatTicks;
    private boolean following;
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
        if (!TacticalSettings.enabled() && !(record.order() instanceof VexOrder.Retreat)) {
            return fail(ErrorKind.FAILED, "Vex execution is disabled on this server");
        }
        if (!dimension.equals(dimension(body))) {
            return fail(ErrorKind.INTERRUPTED, "The agent changed dimensions during a Vex order");
        }
        ticks++;
        return switch (record.order()) {
            case VexOrder.Attack attack -> fight(attack);
            case VexOrder.Follow follow -> follow(follow);
            case VexOrder.Retreat retreat -> retreat(retreat);
            case VexOrder.Skirmish skirmish -> skirmish(skirmish);
        };
    }

    private TaskState fight(VexOrder.Attack order) {
        if (opponent != null && (opponent.isDeadOrDying()
                || opponent.getRemovalReason() == Entity.RemovalReason.KILLED)) {
            return done("Defeated " + order.name());
        }
        if (crystal != null && crystal.getRemovalReason() == Entity.RemovalReason.KILLED) {
            return done("Destroyed " + order.name());
        }
        Entity entity = body.level().getEntity(order.target());
        if (entity instanceof EndCrystal found && found.isAlive()) {
            return breakCrystal(found);
        }
        if (!(entity instanceof LivingEntity target)) {
            return fail(ErrorKind.NOT_FOUND, "Lost " + order.name());
        }
        if (!VexTargeting.admits(body, target, true)) {
            return target.isDeadOrDying() ? done("Defeated " + order.name())
                    : fail(ErrorKind.DENIED, "Vex cannot fight " + order.name());
        }
        opponent = target;
        record.engage(target);
        Verdict permission = Permission.judge(body, Action.attack(target));
        if (!permission.allowed()) {
            return fail(permission.kind() == Verdict.Kind.ASK ? ErrorKind.NEEDS_CONSENT : ErrorKind.DENIED,
                    permission.reason());
        }
        if (target instanceof EnderDragon) {
            // A standing job would detach the caller immediately. Keep this finite job alive
            // through flight, landing and take-off while it still owns a valid dragon target.
            record.extendDeadlineTo(body.level().getGameTime() + 2_400);
        }
        BodyAction action = CombatEngagement.of(body).tick(target);
        if (target.isDeadOrDying()) {
            return done("Defeated " + order.name());
        }
        return check(action);
    }

    private TaskState breakCrystal(EndCrystal found) {
        Verdict permission = Permission.judge(body, Action.attack(found));
        if (!permission.allowed()) {
            return fail(permission.kind() == Verdict.Kind.ASK ? ErrorKind.NEEDS_CONSENT : ErrorKind.DENIED,
                    permission.reason());
        }
        if (found != crystal) {
            if (crystalAttack != null) {
                crystalAttack.stop();
            }
            crystal = found;
            crystalAttack = new CrystalAttack(body, crystal);
        }
        BodyAction action = crystalAttack.tick();
        if (crystal.getRemovalReason() == Entity.RemovalReason.KILLED) {
            return done("Destroyed the End crystal");
        }
        return action.status() == BodyAction.Status.MISSED ? fail(ErrorKind.NO_PATH, action.detail()) : check(action);
    }

    private TaskState follow(VexOrder.Follow order) {
        ServerPlayer leader = server.getPlayerList().getPlayer(order.player());
        if (leader == null || leader.level() != body.level() || !leader.isAlive()) {
            pauseFollow();
            return order.owner() ? finishFollowAt(order.duration())
                    : fail(ErrorKind.NOT_FOUND, "The escort target left this dimension");
        }
        BodyAction action = vex.tickOrders(() -> {
            if (!following) {
                BotManager.setFollowTarget(name, leader.getScoreboardName(), order.formation(), order.distance(), order.elytra());
                following = true;
            }
        });
        return timed(action, order.duration(), "Escort duration ended");
    }

    private void pauseFollow() {
        if (following) {
            vex.stop();
            BotManager.clearFollowTarget(name);
            following = false;
        }
    }

    private TaskState finishFollowAt(int duration) {
        return ticks >= duration ? done("Escort duration ended") : TaskState.RUNNING;
    }

    private TaskState retreat(VexOrder.Retreat order) {
        double distance = body.position().distanceTo(order.origin());
        if (distance >= order.distance()) {
            return done(retreatMessage(order));
        }
        if (!(body.level().getEntity(order.target()) instanceof LivingEntity threat) || !threat.isAlive()) {
            return fail(ErrorKind.NOT_FOUND, "The retreat target is gone");
        }
        if (body.isPassenger()) {
            return fail(ErrorKind.INTERRUPTED, "Dismount to continue the retreat");
        }
        TaskState state = moveAway(order, threat, distance);
        if (state == TaskState.RUNNING && TacticalSettings.enabled()) {
            CombatEngagement.of(body).healDuringRetreat(threat);
        }
        return state;
    }

    private TaskState moveAway(VexOrder.Retreat order, LivingEntity threat, double distance) {
        if (retreatRoute != null) {
            return retreatRoute.tick(body);
        }
        if (distance >= bestRetreatDistance + RETREAT_PROGRESS) {
            bestRetreatDistance = distance;
            stalledRetreatTicks = 0;
        } else {
            stalledRetreatTicks++;
        }
        if (!TacticalSettings.enabled() || body.isInWater() || body.isFallFlying()
                || stalledRetreatTicks >= RETREAT_STALL_TICKS) {
            vex.stop();
            retreat = null;
            StrataMod.LOG.info("[strata-vex] {} continues retreat using Numen navigation", name);
            retreatRoute = new RetreatRoute(order);
            retreatRoute.start(body);
            return retreatRoute.tick(body);
        }
        if (retreat == null) {
            retreat = new HealingController(body, server);
        }
        return check(vex.run(null, () -> ((VexHealingAccess) (Object) retreat).strata$fleeFrom(threat)));
    }

    private static String retreatMessage(VexOrder.Retreat order) {
        return "Moved at least " + order.distance() + " blocks from where the threat was";
    }

    /** Keeps route permissions and the navigation receipt in the same Numen task record. */
    private final class RetreatRoute extends AbstractCompanionTask<VexOrderRecord, Outcome> {
        private final VexOrder.Retreat order;
        private BlockPos rejectedStand;

        private RetreatRoute(VexOrder.Retreat order) {
            super(VexOrderTask.this.body, VexOrderTask.this.record);
            this.order = order;
        }

        @Override
        protected void onStart() {
            nav = Trip.to(body, new EscapeGoal(order.origin(), order.distance(), rejectedStand),
                    Walking.spec(body.level()), BlockPos.containing(order.origin()));
        }

        @Override
        protected TaskState onTick() {
            return switch (nav.tick()) {
                case RUNNING -> TaskState.RUNNING;
                case FAILED -> {
                    fail(nav.failReason(), nav.failType());
                    yield TaskState.FAILED;
                }
                case ARRIVED -> {
                    if (body.position().distanceTo(order.origin()) >= order.distance()) {
                        yield TaskState.SUCCESS;
                    }
                    // A stance can count as arrived when the body is still short of its center.
                    if (rejectedStand != null) {
                        fail("Could not reach the requested distance", FailureType.NO_PATH);
                        yield TaskState.FAILED;
                    }
                    Feet feet = Feet.of(body);
                    rejectedStand = feet == null ? body.blockPosition() : feet.node();
                    stopNav();
                    onStart();
                    yield TaskState.RUNNING;
                }
            };
        }

        @Override
        protected String successMessage() {
            return retreatMessage(order);
        }

        @Override
        protected Outcome value() {
            double left = Math.max(0, order.distance() - body.position().distanceTo(order.origin()));
            return new Outcome(body.getX(), body.getY(), body.getZ(), ticks, walked(body.position(), left).dug());
        }

        private void release() {
            stopNav();
        }
    }

    private record EscapeGoal(Vec3 origin, int distance, BlockPos rejectedStand) implements Goal {
        @Override
        public boolean contains(int x, int y, int z, Stance stance) {
            return (rejectedStand == null || rejectedStand.getX() != x || rejectedStand.getY() != y || rejectedStand.getZ() != z)
                    && origin.distanceToSqr(x + 0.5, stance.feetY(), z + 0.5) >= distance * distance;
        }

        @Override
        public double estimate(int x, int y, int z, Kinematics.Pace pace) {
            return Math.max(0, distance - Math.sqrt(origin.distanceToSqr(x + 0.5, y, z + 0.5))) * pace.sprint();
        }

        @Override public LongSet endCells() { return null; }
        @Override public Heights heights() { return null; }
        @Override public Anchor anchor(Vec3 from) { return null; }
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
        if (crystalAttack != null) {
            crystalAttack.stop();
        } else if (record.order() instanceof VexOrder.Attack attack) {
            if (why != StopReason.PREEMPTED) {
                CombatEngagement.of(body).end(attack.target());
            }
        } else {
            vex.stop();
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
        if (why != StopReason.PREEMPTED && active(body).task == this) {
            active(body).task = null;
        }
        if (why != StopReason.PREEMPTED && retreatRoute != null) {
            retreatRoute.release();
        }
    }

    @Override
    public TaskResult result(TaskState terminal) {
        if (retreatRoute != null) {
            TaskResult routed = retreatRoute.result(error == null ? terminal : TaskState.CANCELLED);
            stop(body, StopReason.REPLACED);
            return error == null ? routed : TaskResult.fail(error, message, null, routed.value());
        }
        Outcome outcome = new Outcome(body.getX(), body.getY(), body.getZ(), ticks, 0);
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

    public static boolean attacking(NumenPlayer body) {
        VexOrderTask task = active(body).task;
        return task != null && task.record.order() instanceof VexOrder.Attack;
    }

    public static boolean attacking(NumenPlayer body, UUID target) {
        VexOrderTask task = active(body).task;
        return task != null && task.record.order() instanceof VexOrder.Attack attack && attack.target().equals(target);
    }

    private static ActiveOrder active(NumenPlayer body) {
        return body.state(ActiveOrder.class, ActiveOrder::new);
    }

    private static String dimension(NumenPlayer body) {
        return body.level().dimension().identifier().toString();
    }
}
