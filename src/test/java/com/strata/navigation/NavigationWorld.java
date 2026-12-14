package com.strata.navigation;

import net.minecraft.SharedConstants;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.Bootstrap;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagLoader;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

import java.util.List;
import java.util.Map;

/** Bind before Numen memoizes the first fluid state, independent of test order. */
final class NavigationWorld {
    private NavigationWorld() {}

    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        if (Fluids.WATER.is(FluidTags.WATER)) return;
        var fluids = (MappedRegistry<Fluid>) BuiltInRegistries.FLUID;
        fluids.prepareTagReload(new TagLoader.LoadResult<>(Registries.FLUID, Map.of(
                FluidTags.WATER, List.of(fluids.wrapAsHolder(Fluids.WATER), fluids.wrapAsHolder(Fluids.FLOWING_WATER)),
                FluidTags.LAVA, List.of(fluids.wrapAsHolder(Fluids.LAVA), fluids.wrapAsHolder(Fluids.FLOWING_LAVA))
        ))).apply();
    }
}
