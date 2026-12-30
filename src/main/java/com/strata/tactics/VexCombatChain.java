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
 * Same-body tactical reflex, scheduled below Numen's flee reflex.
 */
public final class VexCombatChain implements Task, Reflex {

    public static final String ID = "strata_vex_combat";

    private static final long CIRCUIT_BREAK_TICKS = 40;
    static final long LOS_GRACE_TICKS = 40;          // 2 seconds short-occlusion hysteresis
    static final long RELEASE_COOLDOWN_TICKS = 60;   // 3 seconds cooldown after disengagement

    private LivingEntity candidate;
    private LivingEntity engagedEntity;
    private long blockedUntil = Long.MIN_VALUE;
    private long lastVisibleAt = Long.MIN_VALUE;
    private UUID engaged, stalled, cooledTarget;
    private long revisit, releaseCooldownUntil = Long.MIN_VALUE;
    private AttackProgress progress = new AttackProgress();

    static boolean withinLosGrace(long now, long lastVisible) {
        return lastVisible != Long.MIN_VALUE && now - lastVisible <= LOS_GRACE_TICKS;
    }

    static boolean inReleaseCooldown(UUID targetId, UUID cooled, long now, long until, boolean hitByTarget) {
        return targetId != null && targetId.equals(cooled) && now < until && !hitByTarget;
    }

    @Override
    public boolean canRun(NumenPlayer body) {
        if (!body.isAlive() || body.isCreative() || body.isSpectator() || !TacticalSettings.enabled() || body.reflexPaused(ID)) {
            return false;
        }
        long now = body.level().getGameTime();
        if (now < blockedUntil) {
            return false;
        }
        if (engaged != null && engagedEntity != null && engagedEntity.isAlive()
                && engagedEntity.level() == body.level()
                && !VexOrderTask.attacking(body, engaged)
                && VexTargeting.admits(body, engagedEntity, false)
                && AutomaticThreats.canDefendAgainst(body, engagedEntity)) {
            if (StrikePoint.visible(body, engagedEntity)) {
                lastVisibleAt = now;
                candidate = engagedEntity;
                return true;
            }
            if (withinLosGrace(now, lastVisibleAt)) {
                candidate = engagedEntity;
                return true;
            }
            cooledTarget = engaged;
            releaseCooldownUntil = now + RELEASE_COOLDOWN_TICKS;
            CombatEngagement.of(body).end(engaged);
            engaged = null;
            engagedEntity = null;
            lastVisibleAt = Long.MIN_VALUE;
        }
        candidate = CombatEngagement.of(body).selectThreat();
        if (candidate == null || VexOrderTask.attacking(body, candidate.getUUID())
                || !StrikePoint.visible(body, candidate)) return false;
        boolean hitByCandidate = body.hurtTime > 0 && candidate == body.getLastHurtByMob();
        if (inReleaseCooldown(candidate.getUUID(), cooledTarget, now, releaseCooldownUntil, hitByCandidate)) {
            return false;
        }
        boolean allowed = !candidate.getUUID().equals(stalled) || now >= revisit || body.hurtTime > 0
                || StrikePoint.melee(body, candidate) != null;
        if (allowed) {
            lastVisibleAt = now;
        }
        return allowed;
    }

    @Override
    public TaskState tick(NumenPlayer body) {
        LivingEntity target = candidate;
        candidate = null;
        if (!VexTargeting.admits(body, target, false) || !AutomaticThreats.canDefendAgainst(body, target)) {
            return TaskState.RUNNING;
        }
        long now = body.level().getGameTime();
        if (!target.getUUID().equals(engaged)) {
            engaged = target.getUUID();
            engagedEntity = target;
            lastVisibleAt = now;
            progress = new AttackProgress();
            StrataMod.LOG.info("[strata-vex] engaging target={} distance={} body={}",
                    target.getName().getString(), body.distanceTo(target), body.getScoreboardName());
        } else {
            engagedEntity = target;
        }

        int hit = target.getLastHurtByMob()==body ? target.getLastHurtByMobTimestamp() : -1;
        int idle = progress.observe(Math.sqrt(target.getBoundingBox().distanceToSqr(body.getEyePosition())),
                hit,false,false);
        if (idle >= 50 && target instanceof net.minecraft.world.entity.Mob mob
                && !AutomaticThreats.hasRangedAttack(mob) && StrikePoint.melee(body,target)==null
                && body.hurtTime == 0 && !com.strata.navigation.ReturnRisk.of(body).recent(body,engaged)) {
            stalled = engaged;
            revisit = now + 40;
            cooledTarget = engaged;
            releaseCooldownUntil = now + RELEASE_COOLDOWN_TICKS;
            CombatEngagement.of(body).end(engaged);
            engaged = null;
            engagedEntity = null;
            lastVisibleAt = Long.MIN_VALUE;
            return TaskState.RUNNING;
        }
        // Hold position during brief LOS occlusion instead of ping-ponging or tunneling.
        if (!StrikePoint.visible(body, target)) {
            if (withinLosGrace(now, lastVisibleAt)) {
                body.controls().stop();
                body.look().at(target.getBoundingBox().getCenter());
                return TaskState.RUNNING;
            }
            cooledTarget = target.getUUID();
            releaseCooldownUntil = now + RELEASE_COOLDOWN_TICKS;
            CombatEngagement.of(body).end(target.getUUID());
            engaged = null;
            engagedEntity = null;
            lastVisibleAt = Long.MIN_VALUE;
            body.controls().stop();
            return TaskState.RUNNING;
        }
        lastVisibleAt = now;
        BodyAction result = CombatEngagement.of(body).tick(target);
        if (result.refused()) {
            blockedUntil = now + CIRCUIT_BREAK_TICKS;
            StrataMod.LOG.info("[strata-vex] defense paused for {} ticks: {}", CIRCUIT_BREAK_TICKS,
                    result.detail());
            cooledTarget = target.getUUID();
            releaseCooldownUntil = now + RELEASE_COOLDOWN_TICKS;
            CombatEngagement.of(body).end(target.getUUID());
            engaged = null;
            engagedEntity = null;
            lastVisibleAt = Long.MIN_VALUE;
        }
        return TaskState.RUNNING;
    }

    @Override
    public void stop(NumenPlayer body, StopReason why) {
        candidate = null;
        if (engaged != null) {
            StrataMod.LOG.info("[strata-vex] combat released body reason={} companion={}", why, body.getScoreboardName());
            cooledTarget = engaged;
            releaseCooldownUntil = body.level().getGameTime() + RELEASE_COOLDOWN_TICKS;
            engaged = null;
            engagedEntity = null;
            lastVisibleAt = Long.MIN_VALUE;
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
