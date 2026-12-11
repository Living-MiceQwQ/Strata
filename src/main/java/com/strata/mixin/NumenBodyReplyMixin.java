package com.strata.mixin;

import com.dwinovo.numen.api.sdk.ApiFunction;
import com.google.gson.JsonObject;
import com.strata.agent.ModelContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.dwinovo.numen.api.sdk.Dispatcher", remap = false)
abstract class NumenBodyReplyMixin {
    @Inject(method = "value", at = @At("RETURN"))
    private static void strata$limitVitals(ApiFunction function, Object raw, CallbackInfoReturnable<JsonObject> callback) {
        String name = function.fullName();
        JsonObject response = callback.getReturnValue();
        if (("numen.status.self".equals(name) || "numen.inv.eat".equals(name))
                && response.has("value") && response.get("value").isJsonObject()) {
            JsonObject value = response.getAsJsonObject("value");
            value.remove("hunger");
            if ("numen.status.self".equals(name)) {
                value.remove("saturation");
                value.remove("air");
                value.remove("max_air");
                if (value.has("body_state") && value.get("body_state").isJsonPrimitive()) {
                    value.addProperty("body_state", ModelContext.bodyState(value.get("body_state").getAsString()));
                }
            }
        }
    }
}
