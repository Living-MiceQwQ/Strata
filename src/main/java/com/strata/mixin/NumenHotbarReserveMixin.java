package com.strata.mixin;

import com.dwinovo.numen.api.entity.BodyAction;
import com.dwinovo.numen.api.entity.Hotbar;
import com.dwinovo.numen.api.entity.Stacks;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.strata.survival.GearDurability;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.Optional;

@Mixin(value=Hotbar.class, remap=false)
abstract class NumenHotbarReserveMixin {
    @Shadow @Final private ServerPlayer body;

    @Inject(method="hold", at=@At("HEAD"), cancellable=true)
    private void strata$checkSlot(int slot, CallbackInfoReturnable<Optional<BodyAction>> result) {
        if (slot >= 0 && slot < body.getInventory().getContainerSize()
                && GearDurability.protectedItem(body, body.getInventory().getItem(slot))) {
            result.setReturnValue(Optional.empty());
        }
    }

    @ModifyExpressionValue(method="grip", at=@At(value="INVOKE", remap=true,
            target="Lcom/dwinovo/numen/api/entity/Stacks;pick(Lnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/world/item/Item;)Ljava/util/Optional;"))
    private Optional<Stacks.Pick> strata$usable(Optional<Stacks.Pick> pick) {
        return GearDurability.equipPick(body, pick);
    }
}
