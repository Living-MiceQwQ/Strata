package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.api.task.reflex.Reflex;
import com.strata.StrataMod;
import com.strata.body.BodyPorts;

/**
 * Same-body tactical reflex. Registered between Numen's flee and native mob-defense
 * chains, so the native chain remains the fallback when this backend is disabled or
 * circuit-broken.
 */
public final class VexCombatChain implements Task, Reflex {

    public static final String ID = "strata_vex_combat";

    private static final long CIRCUIT_BREAK_TICKS = 40;

    private VexCombatTask fight;
    private long blockedUntil = Long.MIN_VALUE;

    @Override
    public boolean canRun(NumenPlayer body) {
        if (!TacticalSettings.enabled() || body.reflexPaused(ID)) {
            return false;
        }
        long now = body.level().getGameTime();
        if (now < blockedUntil) {
            return false;
        }
        return fight != null || VexTargeting.nearestThreat(body).isPresent();
    }

    @Override
    public TaskState tick(NumenPlayer body) {
        if (fight == null) {
            var target = VexTargeting.nearestThreat(body);
            if (target.isEmpty()) {
                return TaskState.RUNNING;
            }
            fight = new VexCombatTask(BodyPorts.of(body), target.get().getUUID());
        }

        TaskState state = fight.tick(body);
        if (state != TaskState.RUNNING) {
            if (state == TaskState.FAILED) {
                blockedUntil = body.level().getGameTime() + CIRCUIT_BREAK_TICKS;
                StrataMod.LOG.info("[strata-vex] backend failed for {} ticks: {}",
                        CIRCUIT_BREAK_TICKS, fight.failure());
            }
            fight = null;
        }
        return TaskState.RUNNING;
    }

    @Override
    public void stop(NumenPlayer body, StopReason why) {
        if (fight != null) {
            fight.stop(body, why);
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
        return "同一具身体内的 Vex 近战战术反射，失败时让位给 Numen 原生战斗";
    }
}
