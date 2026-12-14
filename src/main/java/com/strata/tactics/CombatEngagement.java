package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.body.BodyAction;
import com.strata.body.BodySchedule;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;

import java.util.UUID;

/** One native controller per opponent, shared by attack, defense and retreat. */
public final class CombatEngagement {
    private static final int RETAIN_TICKS = 40;

    private final NumenPlayer body;
    private final VexDriver driver;
    private LivingEntity opponent;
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

    /** Retain Vex's own weapon, movement, scaffolding and tunnelling decisions on every tick. */
    BodyAction tick(LivingEntity target) {
        select(target);
        if (target instanceof EnderDragon && !body.isUsingItem() && CombatTargets.of(target) == CombatTargets.NORMAL) {
            // Vex searches the hotbar for ranged weapons. Present carried bows there, then let Vex choose.
            int slot = RangedSupport.available(body);
            if (slot >= 9) {
                body.hotbar().hold(slot);
            }
        }
        return driver.tick(target);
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
        // Hand changes must not release the movement keys that the retreat just pressed.
        if (opponent != target) {
            driver.retire();
            opponent = target;
        }
        usedAt = body.level().getGameTime();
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

    void end(UUID target) {
        if (opponent != null && opponent.getUUID().equals(target)) {
            clear();
        }
    }

    private void clear() {
        driver.stop();
        opponent = null;
    }

    public void expire() {
        if (opponent != null && body.level().getGameTime() - usedAt >= RETAIN_TICKS
                && !VexOrderTask.attacking(body, opponent.getUUID()) && !BodySchedule.eating(body)) {
            driver.retire();
            opponent = null;
        }
    }

    public void release() {
        clear();
    }
}
