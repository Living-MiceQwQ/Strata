package com.strata.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.projectile.ShulkerBullet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ShulkerBullet.class)
public interface ShulkerBulletAccess {
    @Accessor("finalTarget") EntityReference<Entity> strata$finalTarget();

    @Accessor("targetDeltaX") double strata$targetDeltaX();

    @Accessor("targetDeltaY") double strata$targetDeltaY();

    @Accessor("targetDeltaZ") double strata$targetDeltaZ();
}
