package com.strata.mixin;

import com.dwinovo.numen.FailureType;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.nav.Walked;
import com.dwinovo.numen.task.base.AbstractCompanionTask;
import com.dwinovo.numen.task.move.FollowCompanionTask;
import com.dwinovo.numen.task.move.FollowTaskRecord;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = FollowCompanionTask.class, remap = false)
abstract class NumenFollowMixin extends AbstractCompanionTask<FollowTaskRecord, Walked> {
    @Unique private Entity strata$leader;

    NumenFollowMixin(NumenPlayer player, FollowTaskRecord record) { super(player, record); }

    @Inject(method = "target", at = @At("RETURN"))
    private void strata$remember(NumenPlayer body, CallbackInfoReturnable<Entity> callback) {
        if (strata$leader == null) strata$leader = callback.getReturnValue();
    }

    @Unique
    private boolean strata$lost() {
        return strata$leader != null && (!strata$leader.isAlive() || strata$leader.level() != player.level()
                || player.level().getEntity(strata$leader.getUUID()) != strata$leader);
    }

    @Inject(method = "canRun", at = @At("HEAD"), cancellable = true)
    private void strata$finishLost(NumenPlayer body, CallbackInfoReturnable<Boolean> result) {
        if (strata$lost()) result.setReturnValue(true);
    }

    @Inject(method = "onTick", at = @At("HEAD"), cancellable = true)
    private void strata$stopFollowing(CallbackInfoReturnable<TaskState> result) {
        if (!strata$lost()) return;
        stopNav();
        fail("Follow target died, left, respawned or changed dimension.", FailureType.TARGET_LOST);
        result.setReturnValue(TaskState.FAILED);
    }
}
