package com.strata.mixin;

import com.dwinovo.numen.api.permission.Action;
import com.strata.tactics.VexBodyControl;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
abstract class VexPlayerPermissionMixin {

    @Inject(method = "attack", at = @At("HEAD"), cancellable = true)
    private void strata$checkAttack(Entity target, CallbackInfo callback) {
        var actor = (ServerPlayer)(Object)this;
        if (com.strata.survival.GearDurability.protectedItem(actor, actor.getMainHandItem())) {
            callback.cancel();
            return;
        }
        if ((Object) this instanceof com.dwinovo.numen.api.entity.NumenPlayer body
                && target instanceof ServerPlayer
                && !com.dwinovo.numen.api.permission.Permission.judge(body, Action.attack(target)).allowed()) {
            callback.cancel();
            return;
        }
        VexBodyControl control = VexBodyControl.active();
        if (control != null && control.controls((ServerPlayer) (Object) this) && !control.allowAttack(target)) {
            callback.cancel();
        }
    }

    @Inject(method = "drop(Z)V", at = @At("HEAD"), cancellable = true)
    private void strata$checkDropHeld(boolean entireStack, CallbackInfo callback) {
        ServerPlayer player = (ServerPlayer) (Object) this;
        if (strata$deniesDrop(player, player.getMainHandItem())) {
            callback.cancel();
        }
    }

    @Inject(method = "drop(Lnet/minecraft/world/item/ItemStack;ZZ)Lnet/minecraft/world/entity/item/ItemEntity;",
            at = @At("HEAD"), cancellable = true)
    private void strata$checkDrop(ItemStack stack, boolean scatter, boolean keepThrower,
                                 CallbackInfoReturnable<ItemEntity> callback) {
        if (strata$deniesDrop((ServerPlayer) (Object) this, stack)) {
            callback.setReturnValue(null);
        }
    }

    private static boolean strata$deniesDrop(ServerPlayer player, ItemStack stack) {
        VexBodyControl control = VexBodyControl.active();
        return control != null && control.controls(player) && !stack.isEmpty()
                && !control.allow(Action.drop(stack.getItem()));
    }
}
