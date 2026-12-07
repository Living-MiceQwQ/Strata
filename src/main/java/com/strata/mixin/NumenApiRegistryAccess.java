package com.strata.mixin;

import com.dwinovo.numen.api.sdk.ApiRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

@Mixin(value = ApiRegistry.class, remap = false)
public interface NumenApiRegistryAccess {
    @Accessor("GROUPS")
    static Map<String, ApiRegistry.Group> strata$groups() {
        throw new AssertionError();
    }
}
