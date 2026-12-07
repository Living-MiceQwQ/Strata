package com.strata.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;
import vexbot.bot.ai.WaterBucketClutchController;

@Mixin(value = WaterBucketClutchController.class, remap = false)
public interface VexClutchAccess {
    @Accessor("clutchWaterPos") BlockPos strata$waterSource();
    @Accessor("collectingClutch") boolean strata$awaitingLanding();
    @Invoker("restoreSlot") void strata$restoreSlot(Inventory inventory);
}
