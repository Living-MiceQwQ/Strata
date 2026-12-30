package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.pickup.PickupReceipt;
import com.strata.pickup.PickupOrigin;
import com.strata.pickup.PickupSources;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.UUID;

@Mixin(ItemEntity.class)
abstract class ItemPickupReceiptMixin implements PickupReceipt {
    @Shadow private UUID target;
    @Unique private NumenPlayer strata$collector;
    @Unique private PickupOrigin strata$origin = PickupOrigin.UNCLAIMED;
    @Unique private PickupSources.Batch strata$batch;

    @Override public PickupOrigin strata$origin() { return strata$origin; }
    @Override public PickupSources.Batch strata$batch() {
        return strata$batch != null && strata$batch.pending() ? strata$batch : null;
    }
    @Override public void strata$mark(PickupOrigin origin, PickupSources.Batch batch) {
        strata$origin = origin;
        strata$batch = batch;
    }
    @Override public boolean strata$availableTo(NumenPlayer body) {
        return (target == null || target.equals(body.getUUID())) && !strata$origin.selfDiscard(body.getUUID());
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void strata$saveOrigin(ValueOutput output, CallbackInfo ci) {
        if (strata$origin.actor() != null) {
            output.store("strata:producer", UUIDUtil.CODEC, strata$origin.actor());
            output.putBoolean("strata:discard", strata$origin.discarded());
            output.putBoolean("strata:requested", strata$origin.requested());
        }
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void strata$loadOrigin(ValueInput input, CallbackInfo ci) {
        UUID actor = input.read("strata:producer", UUIDUtil.CODEC).orElse(null);
        if (actor != null) strata$origin = new PickupOrigin(actor, input.getBooleanOr("strata:discard", false), input.getBooleanOr("strata:requested", false));
    }

    @Inject(method = "tryToMerge", at = @At("HEAD"), cancellable = true)
    private void strata$separateOrigins(ItemEntity other, CallbackInfo ci) {
        // Otherwise a discarded stack can consume a fresh drop and make its provenance unknowable.
        var next = (PickupReceipt) other;
        if (!strata$origin.canMerge(next.strata$origin()) || strata$batch() != next.strata$batch()) ci.cancel();
    }

    @Inject(method = "playerTouch", at = @At("HEAD"), cancellable = true, order = 900)
    private void strata$leaveDiscards(Player player, CallbackInfo ci) {
        if (player instanceof NumenPlayer body && (!com.strata.agent.Abilities.pickup(body)
                || strata$origin.selfDiscard(player.getUUID()))) ci.cancel();
    }

    @Inject(method = "playerTouch", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Player;onItemPickup(Lnet/minecraft/world/entity/item/ItemEntity;)V"))
    private void strata$recordPickup(Player player, CallbackInfo callback) {
        // Vanilla has inserted items by this point. It discards the entity only if the entire stack went in.
        if (player instanceof NumenPlayer body && ((ItemEntity) (Object) this).isRemoved()) {
            strata$collector = body;
            com.strata.pickup.PickupDecisions.received(body, ((ItemEntity)(Object)this).getUUID());
        }
    }

    @Override
    public boolean strata$pickedUpBy(NumenPlayer body) {
        return strata$collector == body;
    }
}
