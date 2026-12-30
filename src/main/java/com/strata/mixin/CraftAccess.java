package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.tools.CraftOps;
import java.util.List;
import java.util.Map;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value=CraftOps.class, remap=false)
public interface CraftAccess {
    @Invoker("ingredientsOf")
    static List<Ingredient> strata$ingredients(CraftingRecipe recipe) { throw new AssertionError(); }
    @Invoker("poolOf")
    static Map<Item,Integer> strata$pool(AbstractContainerMenu menu, NumenPlayer body) { throw new AssertionError(); }
    @Invoker("pickItem")
    static Item strata$pick(Ingredient ingredient, Map<Item,Integer> pool) { throw new AssertionError(); }
    @Invoker("feasibleBatch")
    static int strata$batch(List<Ingredient> ingredients, Map<Item,Integer> pool, int count) { throw new AssertionError(); }
}
