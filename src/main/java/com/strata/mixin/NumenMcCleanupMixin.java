package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.mc.McApi;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.strata.agent.McCleanupPolicy;
import org.spongepowered.asm.mixin.Mixin;

/** Returns result=0 for unambiguous empty-target/no-op cleanup commands instead of aborting Lua. */
@Mixin(value = McApi.class, remap = false)
abstract class NumenMcCleanupMixin {
    @WrapMethod(method = "perform")
    private static McApi.Ran strata$allowEmptyCleanup(NumenPlayer body, String command,
                                                      Operation<McApi.Ran> original) {
        try {
            return original.call(body, command);
        } catch (ApiError error) {
            if (error.kind() == ErrorKind.FAILED
                    && error.data() instanceof McApi.Ran ran
                    && McCleanupPolicy.isEmptyCleanupNoOp(command, ran.output())) {
                return ran;
            }
            throw error;
        }
    }
}
