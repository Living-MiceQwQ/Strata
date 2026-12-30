package com.strata.mixin;

import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(AbstractFurnaceBlockEntity.class)
public interface FurnaceAccess {
    @Invoker("getBurnDuration") int strata$burn(FuelValues fuels, ItemStack stack);
    @Accessor("dataAccess") ContainerData strata$dataAccess();
}
