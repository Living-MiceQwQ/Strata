package com.strata.mixin;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Pure vanilla velocity step at the entity's current pitch and yaw. */
@Mixin(LivingEntity.class)
public interface GlidingAccess {
    @Invoker("updateFallFlyingMovement")
    Vec3 strata$glideStep(Vec3 velocity);
}
