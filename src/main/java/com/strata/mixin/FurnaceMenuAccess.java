package com.strata.mixin;

import net.minecraft.world.inventory.*;
import net.minecraft.world.item.crafting.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AbstractFurnaceMenu.class)
public interface FurnaceMenuAccess {
    @Accessor("recipeType") RecipeType<? extends AbstractCookingRecipe> strata$recipeType();
    @Accessor("data") ContainerData strata$data();
}
