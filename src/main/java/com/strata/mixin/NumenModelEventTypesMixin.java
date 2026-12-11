package com.strata.mixin;

import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.strata.agent.ModelContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = EventTypes.class, remap = false)
abstract class NumenModelEventTypesMixin {
    @Inject(method = "get", at = @At("RETURN"), cancellable = true)
    private static void strata$reflexEventPolicy(String id, CallbackInfoReturnable<EventTypes.Type> callback) {
        EventTypes.Type type = callback.getReturnValue();
        switch (id) {
            case EventTypes.HUNGRY, EventTypes.TARGETED -> callback.setReturnValue(new EventTypes.Type(
                    id, text -> null, text -> null, type.clearedByInterrupt(), false, EventTypes.Delivery.AMBIENT, false));
            case EventTypes.COMPANION_HURT -> callback.setReturnValue(new EventTypes.Type(
                    id, text -> text.replace(ModelContext.HURT_DIRECTIVE, ""), type.chatPreview(),
                    type.clearedByInterrupt(), false, EventTypes.Delivery.AMBIENT, false));
            case EventTypes.REFLEX -> callback.setReturnValue(new EventTypes.Type(
                    id, ModelContext::breathEvent, type.chatPreview(), type.clearedByInterrupt(), false,
                    type.delivery(), type.alwaysUrgent()));
            case EventTypes.TIMER -> callback.setReturnValue(EventTypes.event(id, false));
            default -> { }
        }
    }
}
