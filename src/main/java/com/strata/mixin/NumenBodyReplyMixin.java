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
    @Inject(method="ended",at=@At("RETURN"),cancellable=true)
    private static void strata$partial(com.dwinovo.numen.api.task.TaskResult result,ApiFunction fn,CallbackInfoReturnable<JsonObject> ci) {
        if (!result.success() || fn==null) return;
        var value=ci.getReturnValue().get("value");
        if (value==null || !value.isJsonObject()) return;
        var data=value.getAsJsonObject();
        if (!data.has("observed") || !data.has("status")) return;
        var status=data.get("status").getAsString();
        if (status.equals("partial") || status.equals("failed"))
            ci.setReturnValue(com.dwinovo.numen.script.ApiReply.error(com.dwinovo.numen.script.ErrorKind.FAILED,
                    result.message(),data.has("retry_when") ? data.get("retry_when").getAsString() : null,data));
    }

    @Inject(method="failure(Lcom/dwinovo/numen/api/task/TaskResult;)Lcom/google/gson/JsonObject;",at=@At("RETURN"))
    private static void strata$failure(com.dwinovo.numen.api.task.TaskResult result,CallbackInfoReturnable<JsonObject> ci) {
        var error=ci.getReturnValue().getAsJsonObject("error");
        if (error.has("data") && !error.get("data").isJsonObject()) return;
        var data=error.has("data") ? error.getAsJsonObject("data") : new JsonObject();
        var message=String.valueOf(result.message());
        String reason=message.split(":",2)[0];
        var retry=switch(reason) {
            case "pursuit_deferred" -> "Wait for active threat to clear or return within reach.";
            case "blocked_under_threat","dangerous_route" -> "Wait for danger to subside.";
            case "change_budget_exhausted" -> "Choose a route requiring fewer changes.";
            case "no_path" -> "Change the approach or constraints.";
            case "search_budget_exhausted", "unloaded" -> "Select a nearer waypoint.";
            default -> null;
        };
        if (retry!=null) {
            data.addProperty("reason",reason);
            data.addProperty("retry_when",retry);
        } else if (result.kind()!=null) data.addProperty("reason",result.kind().name().toLowerCase(java.util.Locale.ROOT));
        data.addProperty("status",result.timedOut()?"timeout":result.interrupted()?"interrupted":"failed");
        var observed=com.strata.agent.ActionEffects.describe(result.value());
        if (observed!=null) data.add("observed",observed);
        error.add("data",data);
    }

    @Inject(method = "value", at = @At("RETURN"))
    private static void strata$bodyReply(ApiFunction function, Object raw, CallbackInfoReturnable<JsonObject> callback) {
        String name = function.fullName();
        JsonObject response = callback.getReturnValue();
        if (response.has("value") && response.get("value").isJsonObject()) {
            var value = response.getAsJsonObject("value");
            var observed = com.strata.agent.ActionEffects.describe(raw);
            if (observed != null) {
                value.add("observed", observed);
                value.add("effect", observed.get("effect"));
                for (String field:java.util.List.of("requested","remaining_candidates","picked_items","reason"))
                    if (observed.has(field)) value.add(field,observed.get(field));
                if (raw instanceof com.dwinovo.numen.task.dig.DigCompanionTask.Dug ||
                        raw instanceof com.dwinovo.numen.task.build.BuildCompanionTask.Placed) {
                    value.addProperty("status", com.strata.agent.ActionEffects.status(observed));
                }
                if (observed.has("retry_when")) value.add("retry_when",observed.get("retry_when"));
            }
            if (name.equals("numen.inv.craft") && value.has("crafted"))
                value.addProperty("effect", value.get("crafted").getAsInt() > 0 ? "produced" : "none");
        }
        if (response.has("value") && response.get("value").isJsonObject()) {
            JsonObject value=response.getAsJsonObject("value");
            if (name.equals("numen.status.self") && value.has("body_state") && value.get("body_state").isJsonPrimitive())
                value.addProperty("body_state", ModelContext.bodyState(value.get("body_state").getAsString()));
            if (name.equals("numen.task.status") && value.has("task") && value.get("task").isJsonPrimitive())
                value.addProperty("task",com.strata.api.WorkLuaEntries.helpName(value.get("task").getAsString()));
        }
    }
}
