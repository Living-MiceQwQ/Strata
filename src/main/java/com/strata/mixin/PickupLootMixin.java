package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.strata.pickup.PickupSources;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(LivingEntity.class)
abstract class PickupLootMixin {
    @WrapMethod(method = "dropAllDeathLoot")
    private void strata$markLoot(ServerLevel level, DamageSource cause, Operation<Void> original) {
        LivingEntity victim = (LivingEntity) (Object) this;
        var owner = cause.getEntity() == null ? victim.getKillCredit() : cause.getEntity();
        if (owner instanceof NumenPlayer || PickupSources.killer() != null) {
            PickupSources.loot(owner instanceof NumenPlayer body ? body : null, () -> original.call(level, cause));
        } else {
            original.call(level, cause);
        }
    }
}
