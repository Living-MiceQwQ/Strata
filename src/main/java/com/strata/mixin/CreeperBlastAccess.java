package com.strata.mixin;

import net.minecraft.world.entity.monster.Creeper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Creeper.class)
public interface CreeperBlastAccess {
    @Accessor("swell") int strata$swell();

    @Accessor("maxSwell") int strata$maxSwell();

    @Accessor("explosionRadius") int strata$explosionRadius();
}
