package com.strata.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import vexbot.fakeplayer.bot.BotPlayerActionPack;

@Mixin(value = BotPlayerActionPack.class, remap = false)
public interface VexActionPackAccess {
    @Accessor("holdingJump") boolean strata$isHoldingJump();
}
