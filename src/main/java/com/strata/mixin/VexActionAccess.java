package com.strata.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import vexbot.fakeplayer.bot.BotPlayerActionPack;

@Mixin(value = BotPlayerActionPack.Action.class, remap = false)
public interface VexActionAccess {
    @Accessor("repeats") int strata$repeats();
}
