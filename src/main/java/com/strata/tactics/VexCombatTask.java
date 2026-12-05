package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskState;
import com.strata.StrataMod;
import com.strata.body.BodyAction;
import com.strata.body.BodyPort;
import com.strata.body.MoveIntent;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.Optional;
import java.util.UUID;

/**
 * Same-body tactical controller based on the Vex behavior specification.
 *
 * <p>Shielding, healing and ranged fire are short-lived input modes. They never write
 * directly to the entity, inventory or world. The only actuator is {@link BodyPort},
 * which keeps Numen's permission, cancellation and scheduler rules in force.
 */
final class VexCombatTask implements Task {

    private static final double ATTACK_RANGE = 3.1;
    private static final int MAX_MISSED_SWINGS = 20;
    private static final int MAX_STUCK_TICKS = 80;
    private static final int SHIELD_TICKS = 12;
    private static final int MAX_USE_TICKS = 45;

    private final BodyPort port;
    private final UUID targetId;
    private int missedSwings;
    private int stuckTicks;
    private int modeTicks;
    private int shieldCooldown;
    private int foodAtStart;
    private float healthAtStart;
    private boolean useStarted;
    private VexTacticalMode mode;
    private Item activeItem;
    private String failure = "";

    VexCombatTask(BodyPort port, UUID targetId) {
        this.port = port;
        this.targetId = targetId;
    }

    String failure() {
        return failure;
    }

    @Override
    public TaskState tick(NumenPlayer body) {
        Entity entity = body.level().getEntity(targetId);
        if (!(entity instanceof LivingEntity target) || !target.isAlive()) {
            port.stopAll();
            return TaskState.SUCCESS;
        }
        if (body.distanceTo(target) > VexTargeting.SCAN_RADIUS) {
            port.stopAll();
            return TaskState.SUCCESS;
        }
        if (VexTacticalPolicy.shouldRetreat(body)) {
            port.stopAll();
            return TaskState.SUCCESS;
        }

        if (shieldCooldown > 0) {
            shieldCooldown--;
        }
        if (mode == null) {
            mode = shieldCooldown > 0 ? VexTacticalMode.MELEE : VexTacticalPolicy.choose(body, target);
            modeTicks = 0;
            useStarted = false;
            activeItem = null;
            healthAtStart = body.getHealth();
            foodAtStart = body.getFoodData().getFoodLevel();
            StrataMod.LOG.info("[strata-vex] mode={} target={} distance={} health={}/{}", mode,
                    target.getName().getString(), String.format("%.2f", body.distanceTo(target)),
                    String.format("%.1f", body.getHealth()), String.format("%.1f", body.getMaxHealth()));
        }

        return switch (mode) {
            case HEAL -> heal(body, target);
            case SHIELD -> shield(body, target);
            case RANGED -> ranged(body, target);
            case MELEE -> melee(body, target);
        };
    }

    private TaskState heal(NumenPlayer body, LivingEntity target) {
        modeTicks++;
        port.lookAt(target.getBoundingBox().getCenter());
        port.move(MoveIntent.IDLE);
        if (!useStarted) {
            Optional<Item> food = VexLoadout.healingItem(body);
            if (food.isEmpty()) {
                mode = VexTacticalMode.MELEE;
                modeTicks = 0;
                return TaskState.RUNNING;
            }
            activeItem = food.get();
            BodyAction held = port.holdItem(activeItem, false);
            if (held.refused() || held.status() == BodyAction.Status.MISSED) {
                return fail("could not hold healing item: " + held.detail());
            }
            BodyAction used = port.useItem();
            if (used.refused()) {
                return fail("could not start healing: " + used.detail());
            }
            useStarted = true;
            return TaskState.RUNNING;
        }
        if (body.isUsingItem()) {
            return modeTicks > MAX_USE_TICKS ? fail("healing item use timed out") : TaskState.RUNNING;
        }
        if (body.getHealth() > healthAtStart + 0.1f || body.getFoodData().getFoodLevel() > foodAtStart) {
            StrataMod.LOG.info("[strata-vex] healing completed item={} health={} food={}",
                    activeItem, body.getHealth(), body.getFoodData().getFoodLevel());
            mode = null;
            return TaskState.RUNNING;
        }
        return fail("healing item finished without changing health or hunger");
    }

    private TaskState shield(NumenPlayer body, LivingEntity target) {
        modeTicks++;
        port.lookAt(target.getBoundingBox().getCenter());
        port.move(new MoveIntent(false, true, false, false, false, false, false));
        if (!useStarted) {
            BodyAction held = port.holdItem(Items.SHIELD, true);
            if (held.refused() || held.status() == BodyAction.Status.MISSED) {
                mode = VexTacticalMode.MELEE;
                modeTicks = 0;
                return TaskState.RUNNING;
            }
            BodyAction used = port.useItem();
            if (used.refused()) {
                return fail("could not raise shield: " + used.detail());
            }
            useStarted = true;
            return TaskState.RUNNING;
        }
        if (modeTicks >= SHIELD_TICKS || body.distanceTo(target) > 8.0) {
            port.releaseUse();
            StrataMod.LOG.info("[strata-vex] shield released target={} heldTicks={}",
                    target.getName().getString(), modeTicks);
            shieldCooldown = SHIELD_TICKS;
            mode = VexTacticalMode.MELEE;
            modeTicks = 0;
            useStarted = false;
        }
        return TaskState.RUNNING;
    }

    private TaskState ranged(NumenPlayer body, LivingEntity target) {
        modeTicks++;
        port.lookAt(target.getBoundingBox().getCenter());
        port.move(new MoveIntent(false, false, true, false, false, false, true));
        if (body.distanceTo(target) < 4.0) {
            port.releaseUse();
            mode = VexTacticalMode.MELEE;
            modeTicks = 0;
            useStarted = false;
            return TaskState.RUNNING;
        }
        if (!useStarted) {
            Optional<Item> ranged = VexLoadout.rangedItem(body);
            if (ranged.isEmpty()) {
                mode = VexTacticalMode.MELEE;
                modeTicks = 0;
                return TaskState.RUNNING;
            }
            activeItem = ranged.get();
            BodyAction held = port.holdItem(activeItem, false);
            if (held.refused() || held.status() == BodyAction.Status.MISSED) {
                mode = VexTacticalMode.MELEE;
                modeTicks = 0;
                return TaskState.RUNNING;
            }
            BodyAction used = port.useItem();
            if (used.refused()) {
                return fail("could not draw ranged weapon: " + used.detail());
            }
            useStarted = true;
            return TaskState.RUNNING;
        }
        int drawTicks = activeItem == Items.CROSSBOW ? 15 : 20;
        if (modeTicks >= drawTicks || modeTicks > MAX_USE_TICKS) {
            port.releaseUse();
            StrataMod.LOG.info("[strata-vex] ranged released weapon={} target={} drawTicks={}",
                    activeItem, target.getName().getString(), modeTicks);
            mode = null;
            modeTicks = 0;
            useStarted = false;
        }
        return TaskState.RUNNING;
    }

    private TaskState melee(NumenPlayer body, LivingEntity target) {
        port.lookAt(target.getBoundingBox().getCenter());
        if (body.distanceTo(target) > ATTACK_RANGE) {
            stuckTicks++;
            port.move(new MoveIntent(true, false, false, false, false, false, true));
            if (stuckTicks > MAX_STUCK_TICKS) {
                return fail("could not approach target");
            }
            return TaskState.RUNNING;
        }

        stuckTicks = 0;
        port.move(MoveIntent.IDLE);
        if (body.getAttackStrengthScale(0.0f) < 0.9f) {
            return TaskState.RUNNING;
        }

        BodyAction action = port.attack(target);
        if (action.status() == BodyAction.Status.DONE) {
            missedSwings = 0;
            mode = null;
            if (!target.isAlive()) {
                port.stopAll();
                return TaskState.SUCCESS;
            }
            return TaskState.RUNNING;
        }
        if (action.refused()) {
            return fail(action.status() + ": " + action.detail());
        }
        if (++missedSwings > MAX_MISSED_SWINGS) {
            return fail("target stayed out of the crosshair");
        }
        return TaskState.RUNNING;
    }

    @Override
    public void stop(NumenPlayer body, StopReason why) {
        port.stopAll();
    }

    @Override
    public String name() {
        return VexCombatChain.ID;
    }

    private TaskState fail(String reason) {
        failure = reason;
        port.stopAll();
        return TaskState.FAILED;
    }
}
