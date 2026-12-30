package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.StrataMod;
import com.strata.mixin.VexSwordPvpAccess;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vexbot.bot.ai.WeaponSelector;

/** A single in-progress shot. Never start a draw or unload a stored bolt here. */
public final class ShellShot {
    private final NumenPlayer body;
    private LivingEntity crossbowTarget;
    private long aimedAt;
    private LivingEntity shell, redirect;
    private ItemStack weapon;
    private VexSwordPvpAccess controller;
    private long started, lastTick;
    private long releasingAt;
    private static final int SHELL_TICKS = 120;
    // Cover native draw (20 ticks) or the remaining Vex crossbow cooldown (up to 35 ticks).
    private static final int RELEASE_TIMEOUT = 40;

    private ShellShot(NumenPlayer body) { this.body = body; }

    public static ShellShot of(NumenPlayer body) {
        return body.state(ShellShot.class, () -> new ShellShot(body));
    }

    public void aimingCrossbow(LivingEntity target) {
        crossbowTarget = target;
        aimedAt = body.level().getGameTime();
    }

    boolean pending() { return shell != null; }

    /** Mouse.stopUse normally fires a bow. Keep it for a combat handoff or disarm it safely. */
    public boolean interceptRelease() {
        if (!pending() || !ready(weapon)) return false;
        if (!com.strata.body.BodySchedule.of(body).continuingCombat(body)) cancel();
        return true;
    }

    private boolean ready(ItemStack stack) {
        return body.getMainHandItem() == stack && (stack.is(Items.BOW) && body.getUseItem() == stack
                || stack.is(Items.CROSSBOW) && CrossbowItem.isCharged(stack) && !body.isUsingItem());
    }

    enum Step { APPROACH, OPEN, SWITCH, ALTERNATE }

    static Step decide(long elapsed, boolean closed, boolean changed) {
        if (changed) return Step.SWITCH;
        if (!closed) return Step.OPEN;
        return elapsed >= SHELL_TICKS ? Step.ALTERNATE : Step.APPROACH;
    }

    public boolean tick(VexBodyControl control, VexSwordPvpAccess ai, LivingEntity target) {
        long now = body.level().getGameTime();
        if (pending() && (ai != controller || !ready(weapon) || !TacticalSettings.rangedEnabled())) cancel();
        if (target == null || target != control.target()) return false;
        if (!pending()) {
            if (CombatTargets.of(target) != CombatTargets.HOLD || !TacticalSettings.rangedEnabled()
                    || !ready(body.getMainHandItem())) return false;
            if (!body.getUseItem().is(Items.BOW) && !(crossbowTarget == target && now - aimedAt <= 1)) return false;
            controller = ai;
            shell = target;
            weapon = body.getMainHandItem();
            started = now;
            releasingAt = -1;
            trace("hold", shell);
        }
        lastTick = now;
        if (target != shell) redirect = target;
        Step step = decide(now - started, CombatTargets.of(shell) == CombatTargets.HOLD, redirect != null);
        if (step == Step.ALTERNATE) redirect = VexTargeting.alternate(body, ai, shell);
        if (step == Step.APPROACH) releasingAt = -1;
        else if (releasingAt == -1) releasingAt = now;
        if ((step == Step.ALTERNATE && redirect == null)
                || (redirect != null && !VexTargeting.eligible(body, redirect))
                || (releasingAt >= 0 && now - releasingAt >= RELEASE_TIMEOUT)) {
            cancel();
            return true;
        }
        LivingEntity aim = redirect == null ? shell : redirect;
        if (step == Step.APPROACH) ai.strata$pathFollower().chase(shell);
        else {
            ai.strata$pathFollower().reset();
            control.stopMovement();
        }
        if (!control.aimHeldShot(aim)) {
            cancel();
            return true;
        }
        ai.strata$ranged().tick(aim, WeaponSelector.getType(weapon));
        if (control.refusal() != null || !ready(weapon)) cancel();
        return true;
    }

    private void trace(String action, LivingEntity target) {
        StrataMod.LOG.info("[strata-shot] body={} tick={} action={} target={} elapsed={} distance={}",
                body.getScoreboardName(), body.level().getGameTime(), action, target.getUUID(),
                body.level().getGameTime() - started, body.distanceTo(target));
    }

    void expire() {
        long now = body.level().getGameTime();
        if (pending() && now != lastTick) cancel();
        if (now > aimedAt + 1) crossbowTarget = null;
    }

    void cancel() {
        crossbowTarget = null;
        if (!pending()) return;
        trace(ready(weapon) ? "cancel" : "ended", redirect == null ? shell : redirect);
        if (ready(weapon)) controller.strata$ranged().cancelDraw();
        controller.strata$pathFollower().reset();
        shell = redirect = null;
        controller = null;
        weapon = null;
    }
}
