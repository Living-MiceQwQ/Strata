package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.bot.ai.EnderPearlController;

@Mixin(value = EnderPearlController.class, remap = false)
abstract class VexPearlMixin {
    @Shadow @Final private ServerPlayer bot;

    @Inject(method = {"tryThrow","tryThrowToward","tickDropIn","useHeldPearl","fireEscape","fireOffensive"},
            at = @At("HEAD"), cancellable = true)
    private void strata$reserve(CallbackInfoReturnable<Boolean> callback) {
        if (bot instanceof NumenPlayer && !com.strata.tactics.TacticalSettings.maySpendTacticalPearl(bot.getInventory().countItem(Items.ENDER_PEARL)))
            callback.setReturnValue(false);
    }
}
