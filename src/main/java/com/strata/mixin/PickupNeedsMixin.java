package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.pickup.PickupList;
import com.strata.tactics.SpawnerPolicy;
import com.strata.pickup.PickupNeeds;
import com.strata.pickup.PickupOrigin;
import com.strata.pickup.PickupSources;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
abstract class PickupNeedsMixin {
    @Unique private static final String STRATA_NEEDS = "strata:pickup_needs";

    @Inject(method = "drop(Lnet/minecraft/world/item/ItemStack;ZZ)Lnet/minecraft/world/entity/item/ItemEntity;", at = @At("RETURN"))
    private void strata$ignoreToss(ItemStack stack, boolean spread, boolean trace,
                                   CallbackInfoReturnable<ItemEntity> result) {
        // Numen's inventory drop uses trace=false, so vanilla thrower alone cannot identify discards.
        if ((Object) this instanceof NumenPlayer body && body.isAlive() && !spread && result.getReturnValue() != null) {
            PickupSources.mark(result.getReturnValue(), PickupOrigin.discarded(body.getUUID()), null);
        }
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void strata$writeGoals(ValueOutput output, CallbackInfo ci) {
        if ((Object) this instanceof NumenPlayer body) {
            output.store("strata:spawners", SpawnerPolicy.CODEC, SpawnerPolicy.of(body).overrides);
            output.store(STRATA_NEEDS, PickupList.CODEC, PickupNeeds.of(body));
        }
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void strata$readGoals(ValueInput input, CallbackInfo ci) {
        if ((Object) this instanceof NumenPlayer body) {
            input.read("strata:spawners", SpawnerPolicy.CODEC).ifPresent(SpawnerPolicy.of(body).overrides::putAll);
            input.read(STRATA_NEEDS, PickupList.CODEC).ifPresent(PickupNeeds.of(body)::restore);
        }
    }

    @Inject(method = "restoreFrom", at = @At("TAIL"))
    private void strata$carryGoals(ServerPlayer old, boolean alive, CallbackInfo ci) {
        if ((Object) this instanceof NumenPlayer body && old instanceof NumenPlayer previous) {
            SpawnerPolicy.of(body).overrides.putAll(SpawnerPolicy.of(previous).overrides);
            PickupNeeds.of(body).restore(PickupNeeds.of(previous));
        }
    }
}
