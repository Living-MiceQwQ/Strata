package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.Dispatcher;
import com.dwinovo.numen.script.ApiReply;
import com.dwinovo.numen.script.ErrorKind;
import com.google.gson.JsonObject;
import com.strata.agent.Abilities;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.UUID;
import java.util.function.Consumer;

@Mixin(value = Dispatcher.class, remap = false)
abstract class AbilityDispatchMixin {
    @Inject(method = "serve", at = @At("HEAD"), cancellable = true)
    private static void strata$check(String function, JsonObject args, NumenPlayer body, UUID id, String call,
                                     Consumer<String> reply, CallbackInfo ci) {
        if (body == null) return;
        var abilities = Abilities.live(body);
        if (!abilities.callable(function) && com.dwinovo.numen.api.sdk.ApiRegistry.function(function) != null) {
            reply.accept(ApiReply.error(ErrorKind.DENIED, function + ": " + abilities.explain(function),
                    null, null).toString());
            ci.cancel();
        }
    }
}
