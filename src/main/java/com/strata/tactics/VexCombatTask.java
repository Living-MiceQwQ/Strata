package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskState;
import com.strata.body.BodyAction;
import com.strata.body.BodyPort;
import com.strata.body.MoveIntent;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.UUID;

/**
 * Minimal same-body melee controller. It deliberately owns no Numen or VexBot body
 * object. The Numen body is resolved each tick and all input goes through BodyPort.
 */
final class VexCombatTask implements Task {

    private static final double ATTACK_RANGE = 3.1;
    private static final int MAX_MISSED_SWINGS = 20;
    private static final int MAX_STUCK_TICKS = 80;

    private final BodyPort port;
    private final UUID targetId;
    private int missedSwings;
    private int stuckTicks;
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
