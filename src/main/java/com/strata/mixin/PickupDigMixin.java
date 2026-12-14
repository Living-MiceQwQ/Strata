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
    @Shadow private Drops drops;
    @Shadow private TaskState ending;
    @Unique private PickupSweep strata$sweep;
    @Unique private int strata$pickupTicks;

    protected PickupDigMixin(NumenPlayer player, DigTaskRecord record) {
        super(player, record);
    }

    @Inject(method = "settle", at = @At("HEAD"), cancellable = true)
    private void strata$gatherDrops(CallbackInfoReturnable<TaskState> result) {
        var batch = ((PickupSources.Dig) (Object) drops).strata$batch();
        if (!batch.pending()) return;
        if (strata$sweep == null) strata$sweep = new PickupSweep(batch);
        if (ending == TaskState.SUCCESS && ++strata$pickupTicks <= 1200 && strata$sweep.canRun(player)) {
            r.extendDeadlineTo(player.level().getGameTime() + Drops.SETTLE_TICKS + 20);
            result.setReturnValue(strata$sweep.tick(player));
            return;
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
