package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskRecord;
import com.dwinovo.numen.task.wait.WaitTaskRecord;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.strata.agent.PassiveWaits;
import com.strata.body.BodySchedule;
import com.strata.tactics.CombatEngagement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.dwinovo.numen.api.task.CompanionBrain", remap = false)
abstract class NumenCompanionBrainMixin {
    @Shadow private NumenPlayer body;

    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method="shipResults",at=@At(value="INVOKE",
            target="Lcom/dwinovo/numen/api/event/NumenEvents;taskFinished(Lcom/dwinovo/numen/api/entity/NumenPlayer;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Lcom/dwinovo/numen/api/task/TaskResult;Lcom/dwinovo/numen/api/sdk/ApiFunction;)V"))
    private void strata$deliver(NumenPlayer companion, String id, String tool, String status,
            com.dwinovo.numen.api.task.TaskResult result, com.dwinovo.numen.api.sdk.ApiFunction fn,
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original,
            @com.llamalad7.mixinextras.sugar.Local TaskRecord<?> record) {
        String label = status.equals("done") ? com.strata.agent.ActionEffects.status(record,result)
                : status;
        com.strata.agent.ActionEffects.deliver(record, () -> original.call(companion,id,tool,label,result,fn));
    }

    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/api/task/TaskSelector;select(Ljava/util/List;Lcom/dwinovo/numen/api/task/Task;Lcom/dwinovo/numen/api/task/Task;Ljava/util/List;Lcom/dwinovo/numen/api/entity/NumenPlayer;)Lcom/dwinovo/numen/api/task/Task;"))
    private Task strata$rememberController(Task selected, NumenPlayer companion) {
        BodySchedule.of(companion).selected(companion, selected);
        // A teleport into open air does not itself start flight.
        if (selected == null && companion.isCreative() && !companion.onGround()
                && !companion.isPassenger() && !companion.isSleeping() && !companion.isFallFlying()
                && companion.getAbilities().mayfly && !companion.getAbilities().flying) {
            companion.packets().flying(true);
            if (companion.getAbilities().flying) companion.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        }
        return selected;
    }

    @Inject(method = "assign", at = @At("HEAD"), cancellable = true)
    private void strata$startBackgroundWait(NumenPlayer companion, TaskRecord<?> record, Task runner, CallbackInfo callback) {
        if (record instanceof WaitTaskRecord wait) {
            PassiveWaits.of(companion).start(companion, wait, null);
            callback.cancel();
        }
    }

    @Inject(method = "recordOf", at = @At("RETURN"), cancellable = true)
    private void strata$findWaitingCall(String id, CallbackInfoReturnable<TaskRecord<?>> callback) {
        if (callback.getReturnValue() == null && body != null) {
            callback.setReturnValue(PassiveWaits.of(body).byCall(id));
        }
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void strata$validatePlan(NumenPlayer companion, CallbackInfo callback) {
        com.strata.api.PlanApi.of(companion).beforeTick(companion);
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void strata$finishTick(NumenPlayer companion, CallbackInfo callback) {
        if (!companion.isCreative() && !companion.isSpectator()) {
            com.strata.tactics.GazeGuard.of(companion).adjust(companion,false);
            CombatEngagement.of(companion).expire();
            com.strata.tactics.EndermanWatch.of(companion).tick(companion);
        }
        com.strata.agent.ProgramControl.of(companion).confirm(companion);
        com.strata.navigation.RouteAdvice.of(companion).reconcile(companion);
        com.strata.agent.LootWatch.tick(companion);
        BodySchedule.of(companion).finishTick(companion);
        com.strata.api.PlanApi.of(companion).tick(companion);
        PassiveWaits.of(companion).tick(companion);
    }

    @Inject(method = "dropActiveNoResult", at = @At("HEAD"))
    private void strata$dropWaits(NumenPlayer companion, CallbackInfo callback) {
        com.strata.api.PlanApi.of(companion).cancel();
        PassiveWaits.of(companion).onDeath(companion);
    }

    @Inject(method = "finalizeActive", at = @At("HEAD"))
    private void strata$finishWaits(NumenPlayer companion, CallbackInfo callback) {
        com.strata.api.PlanApi.of(companion).cancel();
        PassiveWaits waits = PassiveWaits.of(companion);
        waits.cancel(TaskRecord.StopCause.BODY_LEFT);
        waits.tick(companion);
    }
}
