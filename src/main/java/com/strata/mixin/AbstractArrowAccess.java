package com.strata.mixin;

import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(AbstractArrow.class)
public interface AbstractArrowAccess {
    @Accessor("baseDamage") double strata$baseDamage();

    @Invoker("isInGround") boolean strata$isInGround();

    @Invoker("getWaterInertia") float strata$waterInertia();

    @Invoker("getPickupItemStackOrigin") ItemStack strata$pickupItemStackOrigin();
}
