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
        candidate = CombatEngagement.of(body).selectThreat();
        return candidate != null && !VexOrderTask.attacking(body, candidate.getUUID());
    }

    @Override
    public TaskState tick(NumenPlayer body) {
        LivingEntity target = candidate;
        candidate = null;
        if (!VexTargeting.admits(body, target, false) || !AutomaticThreats.canDefendAgainst(body, target)) {
            return TaskState.RUNNING;
        }
        if (!target.getUUID().equals(engaged)) {
            engaged = target.getUUID();
            StrataMod.LOG.info("[strata-vex] engaging target={} distance={} body={}",
                    target.getName().getString(), body.distanceTo(target), body.getScoreboardName());
        }

        BodyAction result = CombatEngagement.of(body).defend(target);
        if (result == null || result.refused()) {
            blockedUntil = body.level().getGameTime() + CIRCUIT_BREAK_TICKS;
            StrataMod.LOG.info("[strata-vex] defense fallback for {} ticks: {}", CIRCUIT_BREAK_TICKS,
                    result == null ? "no melee position or usable shot" : result.detail());
            CombatEngagement.of(body).end(target.getUUID());
        }
        return TaskState.RUNNING;
    }

    @Override
    public void stop(NumenPlayer body, StopReason why) {
        candidate = null;
        if (engaged != null) {
            CombatEngagement.of(body).pause(engaged);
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
