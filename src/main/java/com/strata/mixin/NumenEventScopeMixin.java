package com.strata.mixin;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.brain.CompanionLoop;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;
import com.dwinovo.numen.api.task.CompanionTickDispatcher;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.strata.agent.InboxGuard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(value = NumenEvents.class, remap = false)
abstract class NumenEventScopeMixin {
    @org.spongepowered.asm.mixin.injection.ModifyArg(method = "taskFinished", index = 4,
            at = @At(value = "INVOKE", target = "Lcom/dwinovo/numen/api/event/NumenEvents;emit(Lcom/dwinovo/numen/api/entity/NumenPlayer;Ljava/lang/String;Ljava/util/Map;Ljava/lang/String;ZLcom/google/gson/JsonObject;)V"))
    private static boolean strata$expected(boolean urgent,
            @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) NumenPlayer body,
            @com.llamalad7.mixinextras.sugar.Local(argsOnly = true, ordinal = 0) String id,
            @com.llamalad7.mixinextras.sugar.Local(argsOnly = true, ordinal = 2) String status) {
        return urgent && !("done".equals(status) && com.strata.api.PlanApi.of(body).expecting(id));
    }

    @WrapOperation(method = "deliver", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/api/brain/CompanionLoop;push(Ljava/util/List;)V"))
    private static void strata$context(CompanionLoop loop, List<EventQueue.Entry> events, Operation<Void> original,
                                       NumenPlayer body, EventQueue.Entry event) {
        var task = CompanionTickDispatcher.currentTaskFor(body.getUUID());
        var scope = new InboxGuard.Scope(task == null ? "" : task.publicId(), body.level().getGameTime());
        InboxGuard.during(scope, () -> original.call(loop, events));
    }
}
