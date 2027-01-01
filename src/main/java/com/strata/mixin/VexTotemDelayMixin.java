package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.tactics.TotemDelay;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.EffectiveSettings;
import vexbot.bot.ai.OffhandManager;

@Mixin(value = OffhandManager.class, remap = false)
abstract class VexTotemDelayMixin {
    @Inject(method = "totemWaits", at = @At("HEAD"), cancellable = true)
    private static void strata$waitForTotem(ServerPlayer player, CallbackInfoReturnable<Boolean> result) {
        if (player instanceof NumenPlayer body) {
            double seconds = EffectiveSettings.of(player).totemDelay();
            // Native negative delay uses reaction ticks in tickTotem().
            if (seconds > 0) result.setReturnValue(body.state(TotemDelay.class, TotemDelay::new)
                    .waiting(body.level().getGameTime(), seconds));
        }
    }
}
