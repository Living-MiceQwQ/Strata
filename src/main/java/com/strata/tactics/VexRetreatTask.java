package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.permission.Verdict;
import com.strata.StrataMod;
import com.strata.body.BodyPort;
import com.strata.body.BodyPorts;
import com.strata.body.MoveIntent;
import com.strata.mixin.VexHealingAccess;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.item.CrossbowItem;

import vexbot.EffectiveSettings;
import vexbot.bot.ai.CobwebTrapController;
import vexbot.bot.ai.EnderPearlController;
import vexbot.bot.ai.HealingController;
import vexbot.bot.ai.LoadoutManager;
import vexbot.bot.ai.RangedController;
import vexbot.bot.ai.WeaponSelector;
import vexbot.bot.ai.WeaponSelector.WeaponType;

/** Extends Numen's flee reflex with Vex retreat steps, healing and counterfire. */
public final class VexRetreatTask implements Task {
    public static final double LOCAL_RETREAT_RANGE = 12.0;

    private static final String NUMEN_FLEE = "com.dwinovo.numen.task.chain.FleeChain";
    private static final int RECENT_HIT_TICKS = 20;
    private static final int MAX_COUNTER_TICKS = 40;
    private static final int REPOSITION_TICKS = 40;

    private final Task flee;
    private BodyPort port;
    private VexBodyControl control;
    private HealingController healing;
    private LoadoutManager loadout;
    private WeaponSelector weapons;
    private RangedController ranged;
    private LivingEntity counterTarget;
    private WeaponType counterWeapon;
    private int counterTicks;
    private long nextCounterTick;
    private boolean started;
    private boolean vexMovement;

    private VexRetreatTask(Task flee) {
        this.flee = flee;
    }

    public static Task wrap(Task task) {
        return NUMEN_FLEE.equals(task.getClass().getName()) ? new VexRetreatTask(task) : task;
    }

    @Override
    public boolean canRun(NumenPlayer body) {
        return flee.canRun(body);
    }

    @Override
    public TaskState tick(NumenPlayer body) {
        if (!TacticalSettings.enabled()) {
            stopItemUse(body);
            return flee.tick(body);
        }
        if (port == null) {
            port = BodyPorts.of(body);
            healing = new HealingController(body, body.level().getServer());
            healing.setGapTools(new EnderPearlController(body, body.level().getServer()),
                    new CobwebTrapController(body, body.level().getServer()));
            loadout = new LoadoutManager(body);
            weapons = new WeaponSelector(body);
            ranged = new RangedController(body);
        }
        if (control == null) {
            control = new VexBodyControl(body, port);
        }

        LivingEntity attacker = body.getLastHurtByMob();
        if (!AutomaticThreats.canEngage(body, attacker)) {
            attacker = null;
        }
        boolean wasHealing = healing.isHealing();
        boolean nativeRetreat = TacticalSettings.healingEnabled() && attacker != null
                && VexTargeting.admits(body, attacker, false) && body.distanceTo(attacker) <= LOCAL_RETREAT_RANGE
                && EffectiveSettings.of(body.getScoreboardName()).retreat()
                && Permission.judge(body, Action.attack(attacker)).kind() == Verdict.Kind.ALLOW;
        if (nativeRetreat) {
            LivingEntity threat = attacker;
            control.stopMovement();
            boolean moved = control.run(threat, () -> healing.tick(true, threat, false));
            if (healing.isRetreating() && moved && control.refusal() == null) {
                finishCounter(body);
                if (!vexMovement) {
                    flee.stop(body, StopReason.PREEMPTED);
                    StrataMod.LOG.info("[strata-retreat] Vex retreat from {}", threat.getName().getString());
                }
                vexMovement = true;
                return TaskState.RUNNING;
            }
        }
        if (TacticalSettings.healingEnabled() && (nativeRetreat ? healing.isHealing() : healing.tick(false, attacker, false))) {
            finishCounter(body);
            if (!wasHealing) {
                StrataMod.LOG.info("[strata-retreat] healing while fleeing body={}", body.getScoreboardName());
            }
            return moveAway(body, attacker);
        }
        if (healing.isHealing()) {
            healing.abortHealing();
        }
        if (counterTarget != null && tickCounter(body)) {
            return TaskState.RUNNING;
        }

        TaskState state = moveAway(body, attacker);
        if (state == TaskState.RUNNING) {
            tryCounter(body, attacker);
        }
        return state;
    }

    private TaskState moveAway(NumenPlayer body, LivingEntity attacker) {
        if (started && attacker != null && body.distanceTo(attacker) <= LOCAL_RETREAT_RANGE
                && !body.isInWater() && nativeStep(attacker)) {
            if (!vexMovement) {
                flee.stop(body, StopReason.PREEMPTED);
                StrataMod.LOG.info("[strata-retreat] Vex retreat from {}", attacker.getName().getString());
            }
            vexMovement = true;
            return TaskState.RUNNING;
        }
        started = true;
        vexMovement = false;
        return flee.tick(body);
    }

    private boolean nativeStep(LivingEntity attacker) {
        control.stopMovement();
        return control.run(null, () -> ((VexHealingAccess) (Object) healing).strata$fleeFrom(attacker));
    }

    private void tryCounter(NumenPlayer body, LivingEntity attacker) {
        if (!(attacker instanceof RangedAttackMob) || !TacticalSettings.rangedEnabled()
                || body.level().getGameTime() < nextCounterTick
                || body.tickCount - body.getLastHurtByMobTimestamp() > RECENT_HIT_TICKS
                || body.distanceTo(attacker) <= WeaponSelector.RANGE_SWITCH
                || !canShoot(body, attacker)
                || !EffectiveSettings.of(body.getScoreboardName()).useBows()) {
            return;
        }
        loadout.tick();
        WeaponType weapon = weapons.selectWeapon(attacker, body.distanceTo(attacker), false);
        if (weapon != WeaponType.BOW && weapon != WeaponType.CROSSBOW) {
            return;
        }

        // The original flee task keeps its destination and rebuilds the route after the shot.
        flee.stop(body, StopReason.PREEMPTED);
        counterTarget = attacker;
        counterWeapon = weapon;
        counterTicks = 0;
        tickCounter(body);
    }

    private boolean tickCounter(NumenPlayer body) {
        if (!TacticalSettings.rangedEnabled() || counterTicks >= MAX_COUNTER_TICKS
                || weapons.currentType() != counterWeapon || !canShoot(body, counterTarget)) {
            finishCounter(body);
            return false;
        }

        port.move(MoveIntent.IDLE);
        boolean readyToRelease = counterWeapon == WeaponType.BOW ? body.isUsingItem()
                : CrossbowItem.isCharged(body.getMainHandItem());
        ranged.tick(counterTarget, counterWeapon);
        boolean released = counterWeapon == WeaponType.BOW ? !body.isUsingItem()
                : !CrossbowItem.isCharged(body.getMainHandItem());
        if (readyToRelease && released) {
            StrataMod.LOG.info("[strata-retreat] countershot weapon={} target={}",
                    counterWeapon, counterTarget.getName().getString());
            finishCounter(body);
        } else {
            counterTicks++;
        }
        return true;
    }

    private static boolean canShoot(NumenPlayer body, LivingEntity target) {
        return target.isAlive() && target.level() == body.level()
                && body.distanceTo(target) <= RangedController.MAX_RANGE && body.hasLineOfSight(target)
                && Permission.judge(body, Action.attack(target)).kind() == Verdict.Kind.ALLOW;
    }

    private void finishCounter(NumenPlayer body) {
        if (counterTarget != null) {
            ranged.cancelDraw();
            counterTarget = null;
            counterWeapon = null;
            nextCounterTick = body.level().getGameTime() + REPOSITION_TICKS;
        }
    }

    private void stopItemUse(NumenPlayer body) {
        finishCounter(body);
        if (healing != null && healing.isHealing()) {
            healing.abortHealing();
        }
    }

    @Override
    public void stop(NumenPlayer body, StopReason why) {
        stopItemUse(body);
        if (control != null) {
            control.release(healing::reset);
            control = null;
        }
        flee.stop(body, why);
        started = false;
        vexMovement = false;
    }

    @Override
    public String name() {
        return flee.name();
    }
}
