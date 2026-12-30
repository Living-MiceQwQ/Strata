package com.strata.mixin;

import com.dwinovo.numen.act.Drops;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.task.base.AbstractCompanionTask;
import com.dwinovo.numen.task.dig.DigCompanionTask;
import com.dwinovo.numen.task.dig.DigTaskRecord;
import com.strata.pickup.PickupSources;
import com.strata.pickup.PickupSweep;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = DigCompanionTask.class, remap = false)
abstract class PickupDigMixin extends AbstractCompanionTask<DigTaskRecord, DigCompanionTask.Dug> {
    @Shadow @org.spongepowered.asm.mixin.Final private java.util.Set<net.minecraft.core.BlockPos> dug;
    @Inject(method="onTick",at=@At("HEAD"),cancellable=true)
    private void strata$progress(CallbackInfoReturnable<TaskState> result) {
        var work=com.strata.navigation.DiveWork.of(player);
        work.progress(dug.size());
        if (ending==null && work.stalled()) {
            fail("insufficient_air: two surfacing cycles without any excavation",com.dwinovo.numen.FailureType.NO_PATH);
            result.setReturnValue(TaskState.FAILED);
        } else if (strata$collecting) {
            drops.tick();
            strata$collect(result);
        }
    }

    @Unique private int strata$checked;
    @Unique private boolean strata$collecting;
    @Unique private int strata$pause;
    @Inject(method = "onTick", at = @At(value = "FIELD", opcode = org.objectweb.asm.Opcodes.PUTFIELD,
            target = "Lcom/dwinovo/numen/task/dig/DigCompanionTask;walkingTo:Ljava/util/List;"), cancellable = true)
    private void strata$beforeMoving(CallbackInfoReturnable<TaskState> result) {
        if (dug.size() <= strata$checked) return;
        strata$checked = dug.size();
        strata$collecting = true;
        strata$collect(result);
    }

    @Unique private void strata$collect(CallbackInfoReturnable<TaskState> result) {
        var batch = ((PickupSources.Dig) (Object) drops).strata$batch();
        if (strata$sweep == null) strata$sweep = new PickupSweep(batch);
        if (++strata$pickupTicks <= 1200 && strata$sweep.canRun(player)) {
            strata$pause = 0;
            result.setReturnValue(strata$sweep.tick(player));
        } else if (strata$pickupTicks <= 1200 && strata$sweep.paused(player) && ++strata$pause <= 40) {
            result.setReturnValue(TaskState.RUNNING);
        } else {
            strata$stopSweep();
            strata$collecting = false;
            strata$pause = 0;
        }
    }

    @Shadow private boolean justWalked;
    @Unique private int strata$arrivals;
    @Unique private int strata$lastDug;
    @Unique private net.minecraft.world.phys.Vec3 strata$anchor;

    @Inject(method = "walking", at = @At("RETURN"), cancellable = true)
    private void strata$checkArrival(CallbackInfoReturnable<TaskState> result) {
        if (!justWalked || ending != null || result.getReturnValue() != TaskState.RUNNING) return;
        if (strata$anchor == null || strata$lastDug != dug.size()
                || strata$anchor.distanceToSqr(player.position()) > 2.25) {
            strata$anchor = player.position();
            strata$lastDug = dug.size();
            strata$arrivals = 0;
        }
        if (++strata$arrivals >= 12) {
            fail("route_loop: repeated dig arrivals without movement or excavation",
                    com.dwinovo.numen.FailureType.NO_PATH);
            result.setReturnValue(TaskState.FAILED);
        }
    }

    @Shadow private Drops drops;
    @Shadow private TaskState ending;
    @Unique private PickupSweep strata$sweep;
    @Unique private int strata$pickupTicks;

    protected PickupDigMixin(NumenPlayer player, DigTaskRecord record) {
        super(player, record);
    }

    @Inject(method = "settle", at = @At("HEAD"), cancellable = true)
    private void strata$gatherDrops(CallbackInfoReturnable<TaskState> result) {
        if (com.strata.navigation.DiveWork.of(player).recover(player)) {
            result.setReturnValue(TaskState.RUNNING);
            return;
        }
        var batch = ((PickupSources.Dig) (Object) drops).strata$batch();
        if (!batch.pending()) return;
        if (ending == TaskState.SUCCESS) {
            strata$collect(result);
            if (result.isCancelled()) {
                r.extendDeadlineTo(player.level().getGameTime() + Drops.SETTLE_TICKS + 20);
                return;
            }
        }
        strata$stopSweep();
        batch.finish();
        drops.tick();
    }

    @Inject(method = "cleanup", at = @At("HEAD"))
    private void strata$cleanupPickup(CallbackInfo ci) {
        strata$stopSweep();
    }

    @Unique private void strata$stopSweep() {
        if (strata$sweep != null) {
            strata$sweep.stop(player, Task.StopReason.REPLACED);
            strata$sweep = null;
        }
    }
}
