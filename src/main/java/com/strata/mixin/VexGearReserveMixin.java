package com.strata.mixin;

import com.strata.survival.GearDurability;
import net.minecraft.world.entity.player.Inventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vexbot.util.InventoryUtils;

@Mixin(value=InventoryUtils.class, remap=false)
abstract class VexGearReserveMixin {
    @Inject(method="select", at=@At("HEAD"), cancellable=true)
    private static void strata$avoidReserved(Inventory inventory, int slot, CallbackInfo ci) {
        if (Inventory.isHotbarSlot(slot) && GearDurability.protectedItem(inventory.player, inventory.getItem(slot))) {
            ci.cancel();
        }
    }
}
