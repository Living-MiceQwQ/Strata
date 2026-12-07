package com.strata.mixin;

import com.dwinovo.numen.api.sdk.ApiFunction;
import com.dwinovo.numen.api.sdk.FnArgs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = ApiFunction.class, remap = false)
public interface NumenApiFunctionAccess {
    @Invoker("invoke") Object strata$invoke(Object call, FnArgs args);
}
