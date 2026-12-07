package com.strata.mixin;

import com.strata.tactics.VexBodyControl;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.fakeplayer.bot.BotPlayerActionPack;
import vexbot.platform.FabricInternals;

@Mixin(value = FabricInternals.class, remap = false)
abstract class VexFabricInternalsMixin {

    @Inject(method = "actionPack", at = @At("HEAD"), cancellable = true)
    private void strata$forNumen(ServerPlayer player, CallbackInfoReturnable<BotPlayerActionPack> callback) {
        VexBodyControl control = VexBodyControl.active();
        if (control != null && control.controls(player)) {
            callback.setReturnValue(control);
        }
    }
}
