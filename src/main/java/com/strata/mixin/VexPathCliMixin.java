package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vexbot.path.PathCli;

@Mixin(value = PathCli.class, remap = false)
abstract class VexPathCliMixin {
    @Inject(method = "assign", at = @At("HEAD"), cancellable = true)
    private static void strata$skipAssignment(CommandSourceStack source, String path, String bot, CallbackInfo callback) {
        strata$rejectCompanion(source, bot, callback);
    }

    @Inject(method = "spread", at = @At("HEAD"), cancellable = true)
    private static void strata$skipSpread(CommandSourceStack source, String path, String bot, int ordinal, int total,
                                          CallbackInfo callback) {
        strata$rejectCompanion(source, bot, callback);
    }

    private static void strata$rejectCompanion(CommandSourceStack source, String bot, CallbackInfo callback) {
        if (source.getServer().getPlayerList().getPlayerByName(bot) instanceof NumenPlayer) {
            source.sendFailure(Component.literal("[strata] Named-route patrol is unavailable for Numen companions"));
            callback.cancel();
        }
    }
}
