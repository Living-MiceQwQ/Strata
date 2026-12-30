package com.strata.mixin;

import com.dwinovo.numen.api.sdk.EntityLabel;
import com.dwinovo.numen.api.sdk.EntityRef;
import com.strata.api.TargetLookup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.regex.Pattern;

@Mixin(targets = "com.dwinovo.numen.api.sdk.EntityRef$1", remap = false)
abstract class NumenEntityRefCodecMixin {
    private static final Pattern PLAYER_NAME = Pattern.compile("[A-Za-z0-9_]{1,32}");

    @Inject(method = "decode(Ljava/lang/Object;)Lcom/dwinovo/numen/api/sdk/EntityRef;",
            at = @At("HEAD"), cancellable = true)
    private void strata$acceptNameOrUuid(Object data, CallbackInfoReturnable<EntityRef> ci) {
        Object candidate = data;
        if (data instanceof Map<?, ?> map) {
            Object id = map.get("id");
            if (id instanceof String s && EntityLabel.valid(s)) return;
            candidate = id != null ? id : map.get("name");
        }
        if (candidate instanceof String s) {
            String trimmed = s.strip();
            if (!EntityLabel.valid(trimmed)
                    && (TargetLookup.tryUuid(trimmed) != null || PLAYER_NAME.matcher(trimmed).matches())) {
                ci.setReturnValue(new EntityRef(trimmed));
            }
        }
    }
}
