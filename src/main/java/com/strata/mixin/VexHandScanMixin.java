package com.strata.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.strata.survival.GearDurability;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import vexbot.bot.ai.OffhandManager;
import vexbot.bot.ai.WeaponSelector;

@Mixin(value={vexbot.bot.ai.SpearMaceController.class, WeaponSelector.class, OffhandManager.class}, targets={"vexbot.bot.ai.DigPlan","vexbot.bot.ai.DoublePop","vexbot.bot.ai.SpearMaceSwap"}, remap=false)
abstract class VexHandScanMixin {
    @WrapOperation(method={"look","burstMaceAnywhere","lunge3Anywhere","lunge3Spear","burstMace","bestInHotbarScoringAll", "bestInHotbar", "bestShieldInBag", "bestSlot"}, at=@At(value="INVOKE", remap=true,
            target="Lnet/minecraft/world/entity/player/Inventory;getItem(I)Lnet/minecraft/world/item/ItemStack;"))
    private static ItemStack strata$scan(Inventory inventory, int slot, Operation<ItemStack> read) {
        ItemStack stack = read.call(inventory, slot);
        return GearDurability.protectedItem(inventory.player, stack) ? ItemStack.EMPTY : stack;
    }
}
