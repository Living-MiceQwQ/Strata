package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.body.BodyAction;
import com.strata.body.BodySchedule;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import vexbot.EffectiveSettings;

import java.util.UUID;

/** One controller and one approach per opponent, shared by attack, defense and retreat. */
public final class CombatEngagement {
    private static final int MELEE_GRACE_TICKS = 20;
    private static final int RETAIN_TICKS = 40;

    private final NumenPlayer body;
    private final VexDriver driver;
    private LivingEntity opponent;
    private MeleeApproach approach;
    private VexRangedAttack ranged;
    private BlockPos unreachableAt;
    private int meleeGrace;
    private long usedAt;

    private CombatEngagement(NumenPlayer body) {
        this.body = body;
        driver = new VexDriver(body);
    }

    public static CombatEngagement of(NumenPlayer body) {
        return body.state(CombatEngagement.class, () -> new CombatEngagement(body));
    }

    LivingEntity selectThreat() {
        return driver.selectThreat();
    }

    BodyAction defend(LivingEntity target) {
        if (target instanceof Mob mob && AutomaticThreats.hasRangedAttack(mob)
                && AutomaticThreats.hasRangedDefense(body) && body.hasLineOfSight(target)
                && !BodySchedule.of(body).preservesMeal(body)) {
            select(target);
            pause();
            ranged = null;
            return driver.tick(target);
        }
        return tick(target);
    }

    /** Returns null when neither a melee position nor a usable shot could be found. */
    BodyAction tick(LivingEntity target) {
        select(target);
        if (BodySchedule.of(body).preservesMeal(body)) {
            return BodyAction.progress("Finishing the current bite");
        }
        double range = EffectiveSettings.of(body.getScoreboardName()).attackRange();
        boolean visible = body.hasLineOfSight(target);
        if (visible && MeleeApproach.inReach(body, target, range)) {
            meleeGrace = MELEE_GRACE_TICKS;
        }
        if (visible && meleeGrace > 0) {
            meleeGrace--;
            pause();
            approach = null;
            ranged = null;
            return driver.tick(target);
        }
        meleeGrace = 0;
        if (ranged != null) {
            BodyAction shot = ranged.tick(target, driver);
            if (shot != null) {
                return shot;
            }
            ranged = null;
            if (unreachableAt.equals(target.blockPosition())) {
                return null;
            }
        }
        if (approach == null) {
            approach = new MeleeApproach(body);
        }
        if (approach.tick(target, range)) {
            return BodyAction.progress("Moving to a melee position");
        }
        approach.stop();
        approach = null;
        unreachableAt = target.blockPosition();
        ranged = new VexRangedAttack(body);
        return ranged.tick(target, driver);
    }

    public void healDuringRetreat(LivingEntity pursuer) {
        if (!TacticalSettings.healingEnabled() || !body.isAlive()) {
            return;
        }
        LivingEntity target = opponent != null && opponent.isAlive() && opponent.level() == body.level()
                ? opponent : pursuer;
        if (target == null) {
            return;
        }
        select(target);
        // Vanilla advances the bite. Keep Vex's slot and start count until it can see the result.
        if (!body.isUsingItem()) {
            driver.healDuringRetreat(target);
        }
    }

    private void select(LivingEntity target) {
        if (opponent != target) {
            clear();
            opponent = target;
        }
        usedAt = body.level().getGameTime();
    }

    void pause() {
        if (approach != null) {
            approach.stop();
        }
        if (ranged != null) {
            ranged.stop();
        }
    }

    void end(UUID target) {
        if (opponent != null && opponent.getUUID().equals(target)) {
            clear();
        }
    }

    void pause(UUID target) {
        if (opponent != null && opponent.getUUID().equals(target)) {
            pause();
        }
    }

    private void clear() {
        pause();
        driver.stop();
        reset();
    }

    private void reset() {
        approach = null;
        ranged = null;
        unreachableAt = null;
        meleeGrace = 0;
        opponent = null;
    }

    public void expire() {
        if (opponent != null && body.level().getGameTime() - usedAt >= RETAIN_TICKS
                && !VexOrderTask.attacking(body, opponent.getUUID()) && !BodySchedule.eating(body)) {
            driver.retire();
            reset();
        }
    }

    public void release() {
        clear();
    }
}
