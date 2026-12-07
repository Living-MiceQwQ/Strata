package com.strata.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import vexbot.bot.ai.HealingController;

@Mixin(value = HealingController.class, remap = false)
public interface VexHealingAccess {
    @Invoker("fleeFrom") void strata$fleeFrom(LivingEntity threat);
    @Invoker("isDirectionOpen") boolean strata$isDirectionOpen(float yaw);
}
