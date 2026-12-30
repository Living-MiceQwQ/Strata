package com.strata.mixin;

import com.strata.tactics.VexBodyControl;
import com.strata.tactics.VexTargeting;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.BotSettings.Difficulty;
import vexbot.DifficultyParams;
import vexbot.EffectiveSettings;

/** EffectiveSettings is cached. Override reads only while Strata is executing Vex logic. */
@Mixin(value = EffectiveSettings.class, remap = false)
abstract class VexDifficultyMixin {
    @Unique private static final DifficultyParams strata$perfect = DifficultyParams.forPreset(Difficulty.PERFECT);

    // SwordTrade learns techniques from the enum, other controllers read the numeric preset.
    @Inject(method = "difficulty", at = @At("HEAD"), cancellable = true)
    private void strata$techniques(CallbackInfoReturnable<Difficulty> result) {
        if (VexBodyControl.active() != null || VexTargeting.selectingForNumen()) {
            result.setReturnValue(Difficulty.PERFECT);
        }
    }

    @Inject(method = "difficultyParams", at = @At("HEAD"), cancellable = true)
    private void strata$parameters(CallbackInfoReturnable<DifficultyParams> result) {
        if (VexBodyControl.active() != null || VexTargeting.selectingForNumen()) {
            result.setReturnValue(strata$perfect);
        }
    }
}
