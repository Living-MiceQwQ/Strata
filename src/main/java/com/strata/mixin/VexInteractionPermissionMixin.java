package com.strata.mixin;

import com.dwinovo.numen.api.permission.Action;
import com.strata.tactics.VexBodyControl;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
abstract class VexInteractionPermissionMixin {

    @Inject(method = "interactOn", at = @At("HEAD"), cancellable = true)
    private void strata$checkInteraction(Entity entity, InteractionHand hand,
                                         CallbackInfoReturnable<InteractionResult> callback) {
        VexBodyControl control = VexBodyControl.active();
        if (control != null && (Object) this instanceof ServerPlayer player && control.controls(player)
                && !control.allow(Action.useEntity(entity))) {
            callback.setReturnValue(InteractionResult.FAIL);
        }
    }
}
