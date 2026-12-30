package com.strata.mixin;

import com.dwinovo.numen.api.task.TaskRecord;
import com.dwinovo.numen.api.task.TaskResult;
import com.strata.agent.ActionEffects;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=TaskRecord.class, remap=false)
abstract class TaskEffectsMixin {
    @Inject(method="setResult", at=@At("RETURN"))
    private void strata$effect(TaskResult result, CallbackInfo ci) {
        if (result == null) return;
        var task = (TaskRecord<?>)(Object)this;
        com.strata.api.ChildPrograms.finished(task, result);
        var effect = ActionEffects.describe(result.value(), ActionEffects.limit(task), task.publicId());
        if (effect == null) return;
        if (!result.success()) {
            effect.addProperty("task_status",result.timedOut() ? "timeout" : result.interrupted() ? "interrupted" : "failed");
            if (result.kind() != null) effect.addProperty("error",result.kind().name());
            if (result.hint() != null) effect.addProperty("retry_when",result.hint());
            else if (result.value() instanceof com.dwinovo.numen.tools.Clicks.Clicked) effect.remove("retry_when");
        }
        com.strata.StrataMod.LOG.info("[strata-effect] call={} task={} observed={}",
                task.getToolCallId(), task.publicId(), effect);
        ActionEffects.record(task.getToolCallId(), task.publicId(), effect);
    }
}
