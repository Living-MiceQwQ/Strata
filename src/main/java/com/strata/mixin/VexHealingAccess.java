package com.strata.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import vexbot.bot.ai.HealingController;

@Mixin(value = HealingController.class, remap = false)
public interface VexHealingAccess {
    @Invoker("isDirectionOpen") boolean strata$isDirectionOpen(float yaw);
}
