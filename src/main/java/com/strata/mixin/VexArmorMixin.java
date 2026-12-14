package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.strata.navigation.RouteAdvice;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.bot.ai.ArmorManager;

@Mixin(value = ArmorManager.class, remap = false)
abstract class VexArmorMixin {
    @Shadow @Final private ServerPlayer bot;

    @WrapOperation(method = "equipFromInventory", at = @At(value = "INVOKE", remap = true,
            target = "Lvexbot/bot/ai/ArmorEvaluator;getSlot(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/entity/EquipmentSlot;"))
    private EquipmentSlot strata$keepGold(ItemStack upgrade, Operation<EquipmentSlot> getSlot) {
        EquipmentSlot slot = getSlot.call(upgrade);
        return bot instanceof NumenPlayer body && RouteAdvice.protectedSlot(body, slot, upgrade) ? null : slot;
    }

    @Inject(method = "equipTurtleShell", at = @At("HEAD"), cancellable = true)
    private void strata$keepGoldHelmet(Inventory inventory, CallbackInfo ci) {
        if (bot instanceof NumenPlayer body && RouteAdvice.protectedSlot(body, EquipmentSlot.HEAD, ItemStack.EMPTY)) {
            ci.cancel();
        }
    }

    @Inject(method = "tickNavigation", at = @At("HEAD"), cancellable = true)
    private void strata$letNeedsFindArmor(CallbackInfoReturnable<Boolean> result) {
        if (bot instanceof NumenPlayer) result.setReturnValue(false);
    }
}
