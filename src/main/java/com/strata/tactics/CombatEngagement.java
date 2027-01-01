package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.body.BodyAction;
import com.strata.body.BodySchedule;
import net.minecraft.world.entity.LivingEntity;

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

    public String activeTarget() {
        return opponent != null && opponent.isAlive() && body.level().getGameTime() - usedAt <= 1
                ? opponent.getUUID().toString() : "";
    }

    LivingEntity selectThreat() {
        return driver.selectThreat();
    }

    NativeAction action() {
        return ShellShot.of(body).pending() ? NativeAction.ITEM_USE : driver.action();
    }

    boolean committed() {
        return action().committed();
    }

    public static void cancelCharge(NumenPlayer body) {
        var item = body.getUseItem().getItem();
        if (item instanceof net.minecraft.world.item.BowItem
                || item instanceof net.minecraft.world.item.CrossbowItem
                || item instanceof net.minecraft.world.item.TridentItem) body.stopUsingItem();
    }

    public BodyAction tick(LivingEntity target) {
        if (ShellShot.of(body).pending()) {
            // Preserve the same ranged controller when self-defense changes the target.
            opponent = target;
            usedAt = body.level().getGameTime();
        } else select(target);
        return driver.tick(target);
    }

    private long nextBite;
    public boolean exposedToMelee(LivingEntity target) {
        if (!(target instanceof net.minecraft.world.entity.Mob mob) || AutomaticThreats.hasRangedAttack(mob)) return false;
        long now=body.level().getGameTime();
        if (body.distanceToSqr(mob)<12.25 && StrikePoint.visible(body,mob)) nextBite=now+12;
        return now<nextBite;
    }

    public void healDuringRetreat(LivingEntity pursuer) {
        ShellShot.of(body).cancel();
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
        if (!body.isUsingItem() && !exposedToMelee(pursuer)) {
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
        ShellShot.of(body).cancel();
        driver.stop();
        opponent = null;
    }

    public void expire() {
        ShellShot.of(body).expire();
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
