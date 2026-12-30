package com.strata.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;
import vexbot.EffectiveSettings;
import vexbot.bot.ai.HealingController;
import vexbot.bot.ai.PathFollower;
import vexbot.bot.ai.SwordPvpController;

@Mixin(value = SwordPvpController.class, remap = false)
public interface VexSwordPvpAccess {

    @Invoker("findTarget") LivingEntity strata$findTarget();
    @Invoker("findAutoTarget") LivingEntity strata$findAutoTarget(EffectiveSettings settings, String name);
    @Accessor("healingController") HealingController strata$healing();
    @Accessor("rangedController") vexbot.bot.ai.RangedController strata$ranged();
    @Accessor("pathFollower") PathFollower strata$pathFollower();
}
