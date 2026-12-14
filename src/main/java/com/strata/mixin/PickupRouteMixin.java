package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.nav.Walked;
import com.dwinovo.numen.pathing.api.Travel;
import com.dwinovo.numen.task.base.AbstractCompanionTask;
import com.dwinovo.numen.task.move.MoveToCompanionTask;
import com.dwinovo.numen.task.move.MoveToTaskRecord;
import com.strata.navigation.RouteAdvice;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = MoveToCompanionTask.class, remap = false)
abstract class PickupRouteMixin extends AbstractCompanionTask<MoveToTaskRecord, Walked> {
    protected PickupRouteMixin(NumenPlayer player, MoveToTaskRecord record) {
        super(player, record);
    }

    @Inject(method = "onTick", at = @At("RETURN"))
    private void strata$adviseTraveler(CallbackInfoReturnable<TaskState> callback) {
        if (nav != null && r.travel == Travel.WALK && callback.getReturnValue() == TaskState.RUNNING) {
            RouteAdvice.of(player).check(player, r, nav);
        }
    }
}
