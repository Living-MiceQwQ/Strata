package com.strata.mixin;

import com.strata.tactics.TacticalSettings;
import com.strata.tactics.VexBodyControl;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.bot.ai.HealingController;

@Mixin(value = HealingController.class, remap = false)
abstract class VexHealingSettingsMixin {

    @Shadow @Final private ServerPlayer bot;
    @Shadow public abstract void abortHealing();

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void strata$healingEnabled(boolean inCombat, LivingEntity target, boolean crystalling,
                                       CallbackInfoReturnable<Boolean> callback) {
        VexBodyControl control = VexBodyControl.active();
        if (control != null && control.controls(bot) && !TacticalSettings.healingEnabled()) {
            abortHealing();
            callback.setReturnValue(false);
        }
    }
}
