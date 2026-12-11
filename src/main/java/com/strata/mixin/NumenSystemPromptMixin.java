package com.strata.mixin;

import com.strata.api.NativeLuaEntries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.dwinovo.numen.api.agent.request.SystemPromptComposer", remap = false)
abstract class NumenSystemPromptMixin {
    @Inject(method = "core", at = @At("RETURN"), cancellable = true)
    private static void strata$canonicalActions(CallbackInfoReturnable<String> callback) {
        callback.setReturnValue(NativeLuaEntries.updatePrompt(callback.getReturnValue())
                + "\n\n<strata_guidance>Speak in first person and report concrete progress. "
                + "Reflexes handle immediate threats and routine eating. Act on supply reminders when safe. "
                + "Use the current dimension and task state before issuing movement or replacing a task. "
                + "A paused task still exists. A standing task runs until replaced. "
                + "An interrupted, failed, completed or timed out task has ended. "
                + "Report partial progress from actual counts, including when a task ended normally. "
                + "Read the outcome before deciding what to do next.</strata_guidance>");
    }
}
