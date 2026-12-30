package com.strata.mixin;

import com.dwinovo.numen.api.agent.skill.SkillRegistry;
import com.dwinovo.numen.api.script.Modules;
import com.strata.agent.AbilityDocs;
import com.strata.agent.StrataPrompts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.dwinovo.numen.api.agent.request.SystemPromptComposer", remap = false)
abstract class NumenSystemPromptMixin {
    @Inject(method = "compose", at = @At("HEAD"), cancellable = true)
    private static void strata$compose(String persona, Modules modules, SkillRegistry skills,
                                       CallbackInfoReturnable<String> callback) {
        var profile = AbilityDocs.of(modules);
        String body = profile != null && (profile.creative() || profile.spectator())
                ? StrataPrompts.composeCreativeOrSpectator(modules, profile)
                : StrataPrompts.composeSurvival(modules, skills == null ? "" : skills.formatXml(), profile);
        String resolvedPersona = StrataPrompts.composePersona(persona, profile);
        callback.setReturnValue(resolvedPersona.isEmpty() ? body : resolvedPersona + "\n\n" + body);
    }

    @Inject(method = "core", at = @At("HEAD"), cancellable = true)
    private static void strata$core(Modules modules, String skills, CallbackInfoReturnable<String> callback) {
        var profile = AbilityDocs.of(modules);
        if (profile != null && (profile.creative() || profile.spectator())) {
            callback.setReturnValue("\n\n" + StrataPrompts.composeCreativeOrSpectator(modules, profile));
            return;
        }
        callback.setReturnValue("\n\n" + StrataPrompts.composeSurvival(modules, skills, profile));
    }
}
