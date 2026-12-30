package com.strata.mixin;

import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.item.alchemy.PotionContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposes potion contents directly because AreaEffectCloud does not override Entity.get(DataComponentType). */
@Mixin(AreaEffectCloud.class)
public interface AreaEffectCloudAccess {
    @Accessor("potionContents")
    PotionContents strata$potionContents();
}
