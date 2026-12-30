package com.strata.mixin;

import com.dwinovo.numen.api.sdk.ApiFunction;
import com.dwinovo.numen.api.sdk.ApiRegistry;
import com.strata.api.NativeLuaEntries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.dwinovo.numen.api.script.Modules;
import com.dwinovo.numen.script.ScriptCatalog;
import com.strata.agent.AbilityDocs;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.Objects;

@Mixin(value = ApiRegistry.class, remap = false)
abstract class NumenApiRegistryMixin {
    @Inject(method = "catalog", at = @At("RETURN"), cancellable = true)
    private static void strata$bodyCatalog(ScriptCatalog.ModuleSource source, CallbackInfoReturnable<ScriptCatalog> ci) {
        if (!(source instanceof Modules modules)) return;
        var profile = AbilityDocs.of(modules);
        if (profile == null) return;
        var catalog = ci.getReturnValue();
        Map<String, Map<String, ScriptCatalog.Function>> groups = new TreeMap<>();
        catalog.groups().forEach((name, functions) -> {
            var visible = new TreeMap<>(functions);
            visible.keySet().removeIf(fn -> !profile.callable(name + "." + fn));
            if (!visible.isEmpty()) groups.put(name, visible);
        });
        var available = profile.creative() || profile.spectator() ? AbilityDocs.creativeModules(modules) : source;
        ci.setReturnValue(new ScriptCatalog(groups, available, catalog.classes()));
    }

    @Inject(method = "groups", at = @At("RETURN"), cancellable = true)
    private static void strata$exposedGroups(CallbackInfoReturnable<List<ApiRegistry.Group>> callback) {
        callback.setReturnValue(callback.getReturnValue().stream().map(NativeLuaEntries::exposed)
                .filter(Objects::nonNull).toList());
    }

    @Inject(method = "group", at = @At("RETURN"), cancellable = true)
    private static void strata$exposedGroup(String name, CallbackInfoReturnable<ApiRegistry.Group> callback) {
        callback.setReturnValue(NativeLuaEntries.exposed(callback.getReturnValue()));
    }

    @Inject(method = "function", at = @At("HEAD"), cancellable = true)
    private static void strata$rejectRetiredFunction(String name, CallbackInfoReturnable<ApiFunction> callback) {
        if (NativeLuaEntries.retired(name)) {
            callback.setReturnValue(null);
        }
    }
}
