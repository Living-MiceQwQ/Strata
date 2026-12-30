package com.strata.mixin;

import com.strata.api.NativeLuaEntries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.dwinovo.numen.api.script.Modules", remap = false)
abstract class NumenLuaModulesMixin {
    @org.spongepowered.asm.mixin.Unique
    private java.util.UUID strata$id() {
        return ((com.dwinovo.numen.api.script.Modules)(Object)this).companion();
    }

    @Inject(method = "get", at = @At("HEAD"), cancellable = true)
    private void strata$session(String name, CallbackInfoReturnable<com.dwinovo.numen.api.script.Modules.Module> ci) {
        String code = com.strata.agent.WorldModules.temporary(strata$id(), name);
        if (code != null) ci.setReturnValue(new com.dwinovo.numen.api.script.Modules.Module(name, code,
                "[session] " + com.dwinovo.numen.script.ScriptEngine.IN_USE.summary(code),
                com.dwinovo.numen.api.script.Modules.Origin.HERS, false, null));
    }

    @Inject(method = "get", at = @At("RETURN"), cancellable = true)
    private void strata$origin(String name, CallbackInfoReturnable<com.dwinovo.numen.api.script.Modules.Module> ci) {
        var entry = ci.getReturnValue();
        if (entry == null || entry.origin() == com.dwinovo.numen.api.script.Modules.Origin.FACTORY
                || com.strata.agent.WorldModules.temporary(strata$id(), name) != null) return;
        String source = com.strata.agent.WorldModules.describe(strata$id(), name, entry.code());
        if (source != null) ci.setReturnValue(new com.dwinovo.numen.api.script.Modules.Module(
                name, entry.code(), "[world " + source + "] " + java.util.Objects.toString(entry.summary(), ""),
                entry.origin(), entry.newer(), entry.problem()));
    }

    @Inject(method = "names", at = @At("RETURN"), cancellable = true)
    private void strata$names(CallbackInfoReturnable<java.util.List<String>> ci) {
        var extra = com.strata.agent.WorldModules.names(strata$id());
        if (!extra.isEmpty()) ci.setReturnValue(java.util.stream.Stream.concat(ci.getReturnValue().stream(),
                extra.stream()).distinct().sorted().toList());
    }

    @Inject(method = "delete", at = @At("HEAD"), cancellable = true)
    private void strata$remove(String name, CallbackInfoReturnable<String> ci) {
        String previous = com.strata.agent.WorldModules.remove(strata$id(), name);
        if (previous != null) ci.setReturnValue(previous);
    }

    @Inject(method = "save", at = @At("RETURN"))
    private void strata$saved(String name, String code,
            CallbackInfoReturnable<com.dwinovo.numen.api.script.Modules.Saved> ci) {
        com.strata.agent.WorldModules.remove(strata$id(), name);
        com.strata.agent.WorldModules.record(strata$id(), name, code);
    }

    @Inject(method = {"delete", "reset"}, at = @At("RETURN"))
    private void strata$forget(String name, CallbackInfoReturnable<String> ci) {
        if (ci.getReturnValue() != null) com.strata.agent.WorldModules.record(strata$id(), name, null);
    }

    @Inject(method = "textOf", at = @At("RETURN"), cancellable = true)
    private void strata$projectModule(String name, CallbackInfoReturnable<String> callback) {
        String session = com.strata.agent.WorldModules.temporary(strata$id(), name);
        callback.setReturnValue(session != null ? session : NativeLuaEntries.projectModule(name, callback.getReturnValue()));
    }
}
