package com.strata.mixin;

import com.dwinovo.numen.api.sdk.ApiDocs;
import com.dwinovo.numen.api.sdk.ApiFunction;
import com.dwinovo.numen.api.sdk.ApiRegistry;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.dwinovo.numen.script.ScriptType;
import com.strata.api.NativeLuaEntries;
import com.strata.api.WorkLuaEntries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Mixin(value = ApiDocs.class, remap = false)
abstract class NumenApiDocsMixin {
    @Inject(method = "offered", at = @At("RETURN"), cancellable = true)
    private static void strata$unifiedWorkGroups(CallbackInfoReturnable<List<ApiRegistry.Group>> callback) {
        callback.setReturnValue(callback.getReturnValue().stream().map(WorkLuaEntries::documentedGroup).toList());
    }

    @ModifyExpressionValue(method = "help", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/api/sdk/ApiRegistry;group(Ljava/lang/String;)Lcom/dwinovo/numen/api/sdk/ApiRegistry$Group;"))
    private static ApiRegistry.Group strata$unifiedWorkGroupHelp(ApiRegistry.Group group) {
        return WorkLuaEntries.documentedGroup(group);
    }

    @ModifyVariable(method = "help", at = @At("HEAD"), argsOnly = true)
    private static String strata$unifiedWorkHelp(String name) {
        return WorkLuaEntries.helpName(name);
    }

    @Inject(method = "library(Lcom/dwinovo/numen/api/script/Modules;)Ljava/util/Map;", at = @At("RETURN"), cancellable = true)
    private static void strata$unifiedWorkModules(CallbackInfoReturnable<Map<String, ?>> callback) {
        callback.setReturnValue(WorkLuaEntries.documentedLibrary(callback.getReturnValue()));
    }

    @ModifyExpressionValue(method = "metadata", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/api/sdk/ApiRegistry;functions()Ljava/util/List;"))
    private static List<ApiFunction> strata$unifiedWorkMetadata(List<ApiFunction> functions) {
        return WorkLuaEntries.documentedFunctions(functions);
    }

    @Inject(method = {"index", "help", "stubs"}, at = @At("RETURN"), cancellable = true)
    private static void strata$updateExamples(CallbackInfoReturnable<String> callback) {
        callback.setReturnValue(NativeLuaEntries.updateModelReferences(callback.getReturnValue())
                .replace("Your body: health, hunger, position", "Your body: health, position")
                .replace("name, game mode, health, hunger and saturation, position", "name, game mode, health, position")
                .replace("A real timed action: only when the chewing finishes do hunger, saturation and the item's effects "
                        + "(a golden apple's absorption) apply. Health then regenerates from saturation, the same as a real player's.",
                        "The food is consumed and its effects apply when eating finishes.")
                .replace("Stand where you are for a number of seconds, then go on.",
                        "Wait for a number of seconds before continuing this program.")
                .replace("It holds your body like any job: your owner's stop ends it early, and a stopped wait raises interrupted. "
                                + "Up to 600 seconds; for longer, numen.task.timer reminds you without standing still.",
                        "The body remains available. A stopped wait raises interrupted. Use numen.task.timer for reminders over 600 seconds."));
    }

    @ModifyVariable(method = "classText", at = @At("HEAD"), argsOnly = true)
    private static ScriptType.Class strata$bodyResultFields(ScriptType.Class type) {
        Set<String> hidden = switch (type.name()) {
            case "Self" -> Set.of("hunger", "saturation", "air", "max_air");
            case "Ate" -> Set.of("hunger");
            default -> Set.of();
        };
        return hidden.isEmpty() || type.fields() == null ? type
                : new ScriptType.Class(type.name(), type.doc(), type.parent(),
                type.fields().stream().filter(field -> !hidden.contains(field.name())).toList(), type.items(), type.home());
    }
}
