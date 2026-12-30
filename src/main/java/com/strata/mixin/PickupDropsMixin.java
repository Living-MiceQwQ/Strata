package com.strata.mixin;

import com.dwinovo.numen.act.Drops;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.strata.pickup.PickupOrigin;
import com.strata.pickup.PickupReceipt;
import com.strata.pickup.PickupSources;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Deque;
import java.util.Map;

@Mixin(value = Drops.class, remap = false)
abstract class PickupDropsMixin implements PickupSources.Dig {
    @Shadow @Final private static Deque<ServerPlayer> BREAKING;
    @Shadow @Final private static Map<ServerPlayer, Drops> OPEN;
    @Unique private final PickupSources.Batch strata$batch = new PickupSources.Batch();

    @Override public PickupSources.Batch strata$batch() { return strata$batch; }

    @Inject(method = "added", at = @At("HEAD"))
    private static void strata$recordOrigin(Entity entity, CallbackInfo ci) {
        if (!(entity instanceof ItemEntity item)) return;
        NumenPlayer killer = PickupSources.killer();
        if (killer != null) {
            PickupSources.mark(item, PickupSources.targetKill() ? PickupOrigin.requested(killer.getUUID()) : PickupOrigin.earned(killer.getUUID()), null);
        } else if (BREAKING.peek() instanceof NumenPlayer body) {
            Drops dig = OPEN.get(body);
            PickupSources.mark(item, PickupSources.targetBreak(body) ? PickupOrigin.requested(body.getUUID()) : PickupOrigin.earned(body.getUUID()),
                    dig == null ? null : ((PickupSources.Dig) (Object) dig).strata$batch());
        }
    }

    @WrapOperation(method = "settle", at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/entity/item/ItemEntity;onGround()Z"))
    private boolean strata$landAfterPickup(ItemEntity item, Operation<Boolean> onGround) {
        // Leave Numen's original credit for every partial pickup, merger, theft and loss intact.
        return ((PickupReceipt) item).strata$batch() == null && onGround.call(item);
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void strata$releaseTemporaryNeeds(CallbackInfo ci) {
        strata$batch.finish();
    }
}
