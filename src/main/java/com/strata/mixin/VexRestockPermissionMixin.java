package com.strata.mixin;

import com.dwinovo.numen.api.permission.Action;
import com.strata.tactics.VexBodyControl;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vexbot.bot.ai.RestockController;

@Mixin(value = RestockController.class, remap = false)
abstract class VexRestockPermissionMixin {

    @Shadow @Final private ServerPlayer bot;
    @Shadow private BlockPos placedPos;
    @Shadow private BlockPos enderPos;

    @Shadow
    private ItemStack addToInventory(ItemStack stack) {
        throw new AssertionError();
    }

    @Inject(method = {"openCheck", "doExtract"}, at = @At("HEAD"), cancellable = true)
    private void strata$checkOpen(CallbackInfo callback) {
        VexBodyControl control = VexBodyControl.active();
        if (control != null && control.controls(bot) && placedPos != null
                && !control.allow(Action.useBlock(placedPos, bot.level().getBlockState(placedPos)))) {
            callback.cancel();
        }
    }

    @Redirect(method = "doExtract", at = @At(value = "INVOKE",
            target = "Lvexbot/bot/ai/RestockController;addToInventory(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;",
            remap = true))
    private ItemStack strata$checkTake(RestockController restock, ItemStack stack) {
        VexBodyControl control = VexBodyControl.active();
        if (control != null && control.controls(bot) && placedPos != null
                && !control.allow(Action.take(placedPos, bot.level().getBlockState(placedPos), stack.getItem()))) {
            return stack;
        }
        return addToInventory(stack);
    }

    @Inject(method = "recoverPlacedBox", at = @At("HEAD"), cancellable = true)
    private void strata$checkBoxRecovery(CallbackInfo callback) {
        if (strata$deniesBreak(placedPos)) {
            callback.cancel();
        }
    }

    @Inject(method = "mineEnderChest", at = @At("HEAD"), cancellable = true)
    private void strata$checkChestRecovery(CallbackInfo callback) {
        if (strata$deniesBreak(enderPos)) {
            callback.cancel();
        }
    }

    private boolean strata$deniesBreak(BlockPos pos) {
        VexBodyControl control = VexBodyControl.active();
        return control != null && control.controls(bot) && pos != null
                && !control.allow(Action.breakBlock(pos, bot.level().getBlockState(pos)));
    }
}
