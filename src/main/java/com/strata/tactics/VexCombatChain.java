package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.api.task.reflex.Reflex;
import com.strata.StrataMod;
import com.strata.body.BodyAction;
import net.minecraft.world.entity.LivingEntity;

import java.util.UUID;

/**
 * Same-body tactical reflex. Registered between Numen's flee and native mob-defense
 * chains, so the native chain remains the fallback when this backend is disabled or
 * circuit-broken.
 */
public final class VexCombatChain implements Task, Reflex {

    public static final String ID = "strata_vex_combat";

    private static final long CIRCUIT_BREAK_TICKS = 40;

    private VexDriver driver;
    private LivingEntity candidate;
    private long blockedUntil = Long.MIN_VALUE;
    private UUID engaged;

    @Override
    public boolean canRun(NumenPlayer body) {
        if (!TacticalSettings.enabled() || body.reflexPaused(ID)) {
            return false;
        }
        long now = body.level().getGameTime();
        if (now < blockedUntil) {
            return false;
        }
        if (driver == null) {
            driver = new VexDriver(body);
        }
        candidate = driver.selectThreat();
        return candidate != null;
    }

    @Override
    public TaskState tick(NumenPlayer body) {
        LivingEntity target = candidate;
        candidate = null;
        if (!VexTargeting.admits(body, target, false) || !AutomaticThreats.canEngage(body, target)) {
            return TaskState.RUNNING;
        }
        if (!target.getUUID().equals(engaged)) {
            engaged = target.getUUID();
            StrataMod.LOG.info("[strata-vex] engaging target={} distance={} body={}",
                    target.getName().getString(), body.distanceTo(target), body.getScoreboardName());
        }

        BodyAction result = driver.tick(target);
        if (result.refused()) {
            blockedUntil = body.level().getGameTime() + CIRCUIT_BREAK_TICKS;
            StrataMod.LOG.info("[strata-vex] backend failed for {} ticks: {}: {}",
                    CIRCUIT_BREAK_TICKS, result.status(), result.detail());
            stop(body, StopReason.PREEMPTED);
        }
        return TaskState.RUNNING;
    }

    @Override
    public void stop(NumenPlayer body, StopReason why) {
        candidate = null;
        if (driver != null) {
            driver.stop();
        }
        if (engaged != null) {
            StrataMod.LOG.info("[strata-vex] combat released body reason={} companion={}", why, body.getScoreboardName());
            engaged = null;
        }
    }

    @Override
    public String name() {
        return ID;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String describe() {
        return "自动应对正在威胁你的敌人。";
    }
}
