package com.strata.mixin;

import com.strata.tactics.VexBodyControl;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.fakeplayer.bot.BotPlayerActionPack;
import vexbot.util.BotCommands;

@Mixin(value = BotCommands.class, remap = false)
abstract class VexBotCommandsMixin {

    @Inject(method = "getActionPack", at = @At("HEAD"), cancellable = true)
    private static void strata$forNumen(MinecraftServer server, String name,
                                       CallbackInfoReturnable<BotPlayerActionPack> callback) {
        VexBodyControl control = VexBodyControl.active();
        if (control != null && control.controls(server, name)) {
            callback.setReturnValue(control);
        }
    }

    @Inject(method = "stopMoving(Lnet/minecraft/server/level/ServerPlayer;)V", at = @At("HEAD"), cancellable = true)
    private static void strata$stopNumen(ServerPlayer player, CallbackInfo callback) {
        VexBodyControl control = VexBodyControl.active();
        if (control != null && control.controls(player)) {
            control.stopMovement();
            callback.cancel();
        }
    }
}
