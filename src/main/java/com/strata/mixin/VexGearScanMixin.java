package com.strata.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.strata.survival.GearDurability;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import vexbot.bot.ai.*;

/** Filter candidate scans only. Never hide occupied slots from storage or swap operations. */
@Mixin(targets="vexbot.bot.ai.SpearGround", value={HealingController.class, MaceController.class, SpearMaceController.class, ArmorManager.class, OffhandManager.class, WeaponSelector.class, ElytraMaceController.class, ElytraFollowController.class, ElytraSpearController.class, WindBurstElytraController.class, RocketlessElytraController.class}, remap=false)
abstract class VexGearScanMixin {
    @WrapOperation(method={"mace", "findMaceSlot", "canAirHeal", "maceReady", "airSmash", "equipFromInventory", "equipTurtleShell", "findInMainInventory", "pullBestMeleeFromInventory", "findAxeSlot", "findBestChestplateInInventory", "findElytraInInventory", "findElytra", "findSpearAnywhere", "findMaceInHotbar", "findHotbar", "findAnywhere"}, at=@At(value="INVOKE", remap=true,
            target="Lnet/minecraft/world/entity/player/Inventory;getItem(I)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack strata$scan(Inventory inventory, int slot, Operation<ItemStack> read) {
        ItemStack stack = read.call(inventory, slot);
        return GearDurability.protectedItem(inventory.player, stack) ? ItemStack.EMPTY : stack;
    }
}
