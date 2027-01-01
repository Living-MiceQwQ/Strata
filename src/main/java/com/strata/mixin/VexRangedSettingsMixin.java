package com.strata.mixin;

import com.strata.tactics.TacticalSettings;
import com.strata.tactics.VexBodyControl;
import com.strata.tactics.CombatTargets;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.EffectiveSettings;

@Mixin(value = EffectiveSettings.class, remap = false)
abstract class VexRangedSettingsMixin {

    @Inject(method = "useBows", at = @At("HEAD"), cancellable = true)
    private void strata$useBows(CallbackInfoReturnable<Boolean> callback) {
        VexBodyControl control = VexBodyControl.active();
        if (control != null && (!TacticalSettings.rangedEnabled() || CombatTargets.of(control.target()) != CombatTargets.NORMAL)) {
            callback.setReturnValue(false);
        }
    }

    @Inject(method = "useScaffolding", at = @At("HEAD"), cancellable = true)
    private void strata$combatBuilding(CallbackInfoReturnable<Boolean> callback) {
        VexBodyControl control = VexBodyControl.active();
        if (control != null && control.target() != null && !control.handsOnly()) {
            callback.setReturnValue(Boolean.parseBoolean(System.getProperty("strata.vex.scaffolding.enabled", "true")));
        }
    }
}
