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

import java.util.UUID;

/** Supplies objectives and completion to Numen while Vex carries out each tick. */
public final class VexOrderTask implements Task {

    public record Outcome(double x, double y, double z, int ticks, int mined) {}

    private static final int RETREAT_STALL_TICKS = 10;
    private static final double RETREAT_PROGRESS = 0.25;

    private static final class ActiveOrder {
        private VexOrderTask task;
        private final java.util.Map<UUID, Long> reportedKills = new java.util.LinkedHashMap<>();
    }

    public static void markReportedKill(NumenPlayer body, UUID targetId) {
        if (body == null || targetId == null) return;
        ActiveOrder state = active(body);
        long now = body.level().getGameTime();
        state.reportedKills.entrySet().removeIf(e -> now - e.getValue() > 200L);
        state.reportedKills.put(targetId, now);
    }

    public static boolean consumeReportedKill(NumenPlayer body, UUID targetId) {
        if (body == null || targetId == null) return false;
        ActiveOrder state = active(body);
        Long at = state.reportedKills.remove(targetId);
        return at != null && body.level().getGameTime() - at <= 200L;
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
    private final PrecisionShot dragonShot = new PrecisionShot();
    private Breakout retreat;
    private RetreatRoute retreatRoute;
    private double bestRetreatDistance = Double.NEGATIVE_INFINITY;
    private int stalledRetreatTicks;
    private boolean following;
    private Boolean previousFfa;
    private String message;
    private ErrorKind error;
    private int ticks;
    private int pearls;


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
        if (record.order() instanceof VexOrder.Attack attack && attack.original() instanceof EnderDragon) {
            EndCrystalNotice.onDragonAttackStarted(body);
        }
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

    private final AttackRoute approach = new AttackRoute();

    private TaskState fight(VexOrder.Attack order) {
        if (opponent != null && (opponent.isDeadOrDying()
                || opponent.getRemovalReason() == Entity.RemovalReason.KILLED)) {
            markReportedKill(body, opponent.getUUID());
            return done("Defeated " + order.name());
        }
        if (crystal != null && crystal.getRemovalReason() == Entity.RemovalReason.KILLED) {
            return done(crystalDoneMessage(order.name(), crystal.getUUID()));
        }
        Entity entity = body.level().getEntity(order.target());
        if (entity != order.original() || entity.level() != body.level())
            return fail(ErrorKind.NOT_FOUND, "Target left, changed dimension or respawned: " + order.name());
        if (entity instanceof EndCrystal found && found.isAlive()) {
            return breakCrystal(found);
        }
        if (!(entity instanceof LivingEntity target)) {
            return fail(ErrorKind.NOT_FOUND, "Lost " + order.name());
        }
        if (!VexTargeting.admits(body, target, true)) {
            return target.isDeadOrDying() ? done("Defeated " + order.name())
                    : fail(ErrorKind.DENIED, VexTargeting.denial(body, target));
        }
        if (body.isUnderWater() && body.getAirSupply() < 140 && !target.isInWater())
            return fail(ErrorKind.NO_PATH, "Surface before pursuing a land target");
        opponent = target;
        record.engage(target);
        Verdict permission = Permission.judge(body, Action.attack(target));
        if (!permission.allowed()) {
            return fail(permission.kind() == Verdict.Kind.ASK ? ErrorKind.NEEDS_CONSENT : ErrorKind.DENIED,
                    permission.reason());
        }
        if (EndermanWatch.of(body).deferred(body, target) || EndermanWatch.of(body).wouldProvokeAnother(body,target))
            return fail(ErrorKind.NO_PATH, "pursuit_deferred: self-defense watching. Retry when in reach or after observation.");
        if (target instanceof EnderDragon) {
            // A standing job would detach the caller immediately. Keep this finite job alive
            // through flight, landing and take-off while it still owns a valid dragon target.
            long now = body.level().getGameTime();
            record.extendDeadlineTo(now + 2_400);
            if (CombatTargets.of(target) == CombatTargets.NORMAL && body.hurtTime == 0
                    && body.distanceTo(target) > RangedTactics.MIN_BOW_RANGE) {
                var engagement = CombatEngagement.of(body);
                if (!dragonShot.busy(now) && !engagement.committed() && dragonShot.start(body,target))
                    engagement.end(target.getUUID());
                if (dragonShot.busy(now) && dragonShot.tick(body,target)) return TaskState.RUNNING;
            } else dragonShot.cancel();
        }
        if (!(target instanceof EnderDragon) && com.strata.navigation.ReturnRisk.of(body).exposed(body))
            return fail(ErrorKind.NO_PATH, "dangerous_route: pursuit interrupted by continuing danger");
        if (!(target instanceof EnderDragon) && approach.moving(body,target,record.getDeadlineGameTime() - body.level().getGameTime()))
            return approach.failure() == null ? TaskState.RUNNING : fail(ErrorKind.NO_PATH, approach.failure());
        int pearlStart = body.getInventory().countItem(net.minecraft.world.item.Items.ENDER_PEARL);
        BodyAction action = CombatEngagement.of(body).tick(target);
        pearls += Math.max(0, pearlStart - body.getInventory().countItem(net.minecraft.world.item.Items.ENDER_PEARL));
        if (target.isDeadOrDying()) {
            markReportedKill(body, target.getUUID());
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
        if (found != crystal && !CrystalBlast.canDetonate(body, found))
            return fail(ErrorKind.DENIED, "Crystal explosion would affect protected blocks.");
        if (found != crystal) {
            if (crystalAttack != null) {
                crystalAttack.stop();
            }
            crystal = found;
            crystalAttack = new CrystalAttack(body, crystal);
        }
        BodyAction action = crystalAttack.tick();
        if (crystal.getRemovalReason() == Entity.RemovalReason.KILLED) {
            return done(crystalDoneMessage("the End crystal", crystal.getUUID()));
        }
        return action.status() == BodyAction.Status.MISSED ? fail(ErrorKind.NO_PATH, action.detail()) : check(action);
    }

    private String crystalDoneMessage(String label, UUID destroyedId) {
        String base = "Destroyed " + label;
        String notice = EndCrystalNotice.onCrystalDestroyed(body, destroyedId);
        return notice == null ? base : base + ". " + notice;
    }

    private TaskState follow(VexOrder.Follow order) {
        ServerPlayer leader = server.getPlayerList().getPlayer(order.player());
        if (leader == null || leader.level() != body.level() || !leader.isAlive() || leader != order.original()) {
            pauseFollow();
            return fail(ErrorKind.NOT_FOUND, "Escort target died, left, changed dimension or respawned");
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
        if (retreat == null) retreat = new Breakout();
        if (stalledRetreatTicks < RETREAT_STALL_TICKS && retreat.move(body, threat)) return TaskState.RUNNING;
        vex.stop();
        retreat = null;
        body.controls().releaseAll();
        retreatRoute = new RetreatRoute(order);
        retreatRoute.start(body);
        return retreatRoute.tick(body);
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
        if (!PlayerCombat.pvp(body.level())) {
            return fail(ErrorKind.DENIED, "PvP is disabled on this server");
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
        com.strata.StrataMod.LOG.info("[strata-order] body={} uuid={} tick={} task={} reason={} detail={}",
                body.getScoreboardName(), body.getUUID(), body.level().getGameTime(), record.publicId(), why, message);
        dragonShot.cancel();
        if (active(body).task == this && record.order() instanceof VexOrder.Attack) CombatEngagement.cancelCharge(body);
        if (crystalAttack != null) {
            crystalAttack.stop();
        } else if (record.order() instanceof VexOrder.Attack attack) {
            approach.stop();
            if (active(body).task == this) {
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
        if (record.blocked) {
            error=ErrorKind.NO_PATH;
            message="blocked_under_threat: pursuit stopped. Self-defense remains active.";
        }
        if (retreatRoute != null) {
            TaskResult routed = retreatRoute.result(error == null ? terminal : TaskState.CANCELLED);
            stop(body, StopReason.REPLACED);
            return error == null ? routed : TaskResult.fail(error, message, null, routed.value());
        }
        approach.stop();
        if (message != null && (message.startsWith("attack_stalled") || pearls > 0 || approach.mined > 0 || approach.placed > 0))
            message += " (pearls used " + pearls + ", approach dug " + approach.mined + ", placed " + approach.placed + ")";
        Outcome outcome = new Outcome(body.getX(), body.getY(), body.getZ(), ticks, approach.mined);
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

    public void launched(net.minecraft.world.entity.projectile.arrow.AbstractArrow arrow) {
        if (!(record.order() instanceof VexOrder.Attack attack)) return;
        var target = attack.original();
        var now = body.level().getGameTime();
        com.strata.StrataMod.LOG.info("[strata-arrow] body={} task={} target={} entity={} id={} tick={} velocity={}",
                body.getUUID(),record.publicId(),target.getUUID(),target.getId(),arrow.getUUID(),now,arrow.getDeltaMovement());
        approach.launched(now, arrow, target);
    }

    public static BowRelease bow(NumenPlayer body, LivingEntity target) {
        var owner = attackOwner(body);
        return owner != null && owner.opponent == target && !(target instanceof EnderDragon)
                && CombatTargets.of(target) == CombatTargets.NORMAL ? owner.approach.bow : null;
    }

    public void contacted(net.minecraft.world.entity.projectile.Projectile arrow, net.minecraft.world.phys.HitResult hit) {
        approach.contacted(body,arrow,hit);
    }

    public static VexOrderTask attackOwner(NumenPlayer body) {
        var task = active(body).task;
        return task != null && task.record.order() instanceof VexOrder.Attack ? task : null;
    }

    public static void edited(NumenPlayer body, net.minecraft.core.BlockPos pos, boolean dug) {
        var owner = active(body).task;
        if (owner != null && owner.record.order() instanceof VexOrder.Attack)
            owner.approach.edited(pos, dug);
    }

    static boolean ordered(NumenPlayer body, LivingEntity entity) {
        var task = active(body).task;
        return task != null && task.record.order() instanceof VexOrder.Attack attack && attack.original() == entity;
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
