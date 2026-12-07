package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskState;
import com.strata.mixin.VexClutchAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import vexbot.bot.ai.WaterBucketClutchController;

/** Lets the water-bucket controller run under Numen's existing unplanned-fall reflex. */
public final class VexClutchTask implements Task {

    private final Task fallback;
    private WaterBucketClutchController vex;
    private boolean saving;
    private boolean fallbackThisFall;

    private VexClutchTask(Task fallback) {
        this.fallback = fallback;
    }

    public static Task wrap(Task task) {
        return task.getClass().getName().equals("com.dwinovo.numen.task.chain.MLGChain")
                ? new VexClutchTask(task) : task;
    }

    @Override
    public boolean canRun(NumenPlayer body) {
        if (body.onGround() || body.isInWater()) {
            fallbackThisFall = false;
        }
        return saving || fallback.canRun(body);
    }

    @Override
    public TaskState tick(NumenPlayer body) {
        if (!TacticalSettings.enabled()) {
            finish(body);
            return fallback.tick(body);
        }
        if (saving || !fallbackThisFall && body.fallDistance >= 4.0 && !body.isInWater()) {
            if (vex == null) {
                vex = new WaterBucketClutchController(body);
            }
            VexClutchAccess state = (VexClutchAccess) (Object) vex;
            boolean handled = vex.tick();
            BlockPos source = state.strata$waterSource();
            boolean clutchInProgress = handled && (!state.strata$awaitingLanding() || source != null);
            boolean waterInReach = source != null && body.getEyePosition().distanceToSqr(Vec3.atCenterOf(source)) <= 20.25;
            if (clutchInProgress || waterInReach) {
                saving = true;
                body.controls().releaseAll();
                return TaskState.RUNNING;
            }
            finish(body);
            fallbackThisFall = !body.onGround() && !body.isInWater();
        }
        return fallback.tick(body);
    }

    private void finish(NumenPlayer body) {
        if (vex != null) {
            ((VexClutchAccess) (Object) vex).strata$restoreSlot(body.getInventory());
            vex = null;
        }
        saving = false;
    }

    @Override
    public void stop(NumenPlayer body, StopReason why) {
        finish(body);
        fallbackThisFall = false;
        fallback.stop(body, why);
    }

    @Override
    public String name() {
        return fallback.name();
    }
}
