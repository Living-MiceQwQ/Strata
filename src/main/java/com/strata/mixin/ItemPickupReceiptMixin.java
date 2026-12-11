package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.pickup.PickupReceipt;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemEntity.class)
abstract class ItemPickupReceiptMixin implements PickupReceipt {
    @Unique private NumenPlayer strata$collector;

    @Inject(method = "playerTouch", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Player;onItemPickup(Lnet/minecraft/world/entity/item/ItemEntity;)V"))
    private void strata$recordPickup(Player player, CallbackInfo callback) {
        // Vanilla has inserted items by this point. It discards the entity only if the entire stack went in.
        if (player instanceof NumenPlayer body && ((ItemEntity) (Object) this).isRemoved()) {
            strata$collector = body;
        }
    }

    @Override
    public boolean strata$pickedUpBy(NumenPlayer body) {
        return strata$collector == body;
    }
}
