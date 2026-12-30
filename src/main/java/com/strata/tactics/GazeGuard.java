package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.body.BodySchedule;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.phys.Vec3;
import java.util.List;

public final class GazeGuard {
    private long tick = Long.MIN_VALUE;
    private List<EnderMan> nearby = List.of();
    private long avoided = -100;
    private long conflict = -1;
    private int repeated;
    private String task;

    private void bind(NumenPlayer body) {
        var current = com.dwinovo.numen.api.task.CompanionTickDispatcher.currentTaskFor(body.getUUID());
        String id = current == null ? null : current.publicId();
        if (!java.util.Objects.equals(task, id)) {
            task = id;
            repeated = 0;
            conflict = -1;
        }
    }

    public static GazeGuard of(NumenPlayer body) {
        return body.state(GazeGuard.class, GazeGuard::new);
    }

    public boolean unsafe(NumenPlayer body, Vec3 direction) {
        if (BodySchedule.of(body).emergency() || !LivingEntity.PLAYER_NOT_WEARING_DISGUISE_ITEM.test(body))
            return false;
        long now = body.level().getGameTime();
        if (now != tick) {
            nearby = com.strata.navigation.ThreatField.nearby(body)
                             .stream()
                             .filter(EnderMan.class::isInstance)
                             .map(EnderMan.class::cast)
                             .toList();
            tick = now;
        }
        for (EnderMan mob : nearby) {
            if (!mob.isAlive() || mob.isCreepy() || mob.getTarget() != null
                    || VexOrderTask.attacking(body, mob.getUUID()))
                continue;
            Vec3 delta = mob.getEyePosition().subtract(body.getEyePosition());
            if (direction.dot(delta.normalize()) > 1 - 0.025 / Math.max(0.01, delta.length())
                    && body.hasLineOfSight(mob))
                return true;
        }
        return false;
    }

    public void adjust(NumenPlayer body, boolean precise) {
        if (!unsafe(body, body.getViewVector(1)))
            return;
        float pitch = body.getXRot();

        for (int offset : new int[] {4, -4, 10, -10, 25, -25, 60}) {
            float next = Math.clamp(pitch + offset, -90, 90);
            if (!unsafe(body, Vec3.directionFromRotation(next, body.getYRot()))) {
                body.setXRot(next);
                if (body.level().getGameTime() - avoided >= 100) {
                    avoided = body.level().getGameTime();
                    com.strata.StrataMod.LOG.info(
                            "[strata-gaze] pitch={} adjusted={} precise={}", pitch, next, precise);
                }
                break;
            }
        }
        if (precise)
            blocked(body);
    }

    public void blocked(NumenPlayer body) {
        bind(body);
        long now = body.level().getGameTime();
        if (now != conflict)
            repeated = now - conflict <= 5 ? repeated + 1 : 1;
        conflict = now;
    }

    public boolean sidestep(NumenPlayer body) {
        bind(body);
        if (repeated < 3 || repeated >= 10 || body.level().getGameTime() - conflict != 1 || !body.onGround()
                || body.isUsingItem() || BodySchedule.of(body).emergency() || BodySchedule.of(body).combat())
            return false;
        var field = com.strata.navigation.ThreatField.sample(body);
        Vec3 left = Vec3.directionFromRotation(0, body.getYRot() - 90);
        for (int side : new int[] {1, -1}) {
            Vec3 delta = left.scale(side * 0.5);
            Vec3 pos = body.position().add(delta);
            var below = net.minecraft.core.BlockPos.containing(pos).below();
            if (!body.level().hasChunkAt(below) || !body.level().getBlockState(below).isSolidRender()
                    || !body.level().getBlockState(below.above()).isAir()
                    || !body.level().noCollision(body, body.getBoundingBox().expandTowards(delta))
                    || field.danger(body.level(), pos.x, pos.y, pos.z, 5, List.of()) > 0)
                continue;
            body.controls().releaseAll();
            body.controls().press(side == 1 ? com.dwinovo.numen.api.entity.Controls.Key.LEFT
                                            : com.dwinovo.numen.api.entity.Controls.Key.RIGHT);
            return true;
        }
        return false;
    }

    public boolean stuck(NumenPlayer body) {
        bind(body);
        if (repeated < 10 || body.level().getGameTime() - conflict > 2)
            return false;
        repeated = 0;
        return true;
    }
}
