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
    @Accessor("crystalPvpController") vexbot.bot.ai.CrystalPvpController strata$crystalPvp();
    @Accessor("anchorPvpController") vexbot.bot.ai.AnchorPvpController strata$anchorPvp();
    @Accessor("maceController") vexbot.bot.ai.MaceController strata$mace();
    @Accessor("elytraMaceController") vexbot.bot.ai.ElytraMaceController strata$elytraMace();
    @Accessor("tridentMaceController") vexbot.bot.ai.TridentMaceController strata$tridentMace();
    @Accessor("spearMaceController") vexbot.bot.ai.SpearMaceController strata$spearMace();
    @Accessor("windBurstElytraController") vexbot.bot.ai.WindBurstElytraController strata$windBurstElytra();
    @Accessor("potionController") vexbot.bot.ai.PotionController strata$potion();
    @Accessor("strafeController") vexbot.bot.ai.StrafeController strata$strafe();
    @Accessor("tunnelController") vexbot.bot.ai.TunnelController strata$tunnel();
    @Accessor("scaffoldController") vexbot.bot.ai.ScaffoldController strata$scaffold();
    @Accessor("enderPearlController") vexbot.bot.ai.EnderPearlController strata$enderPearl();
    @Accessor("fireEscapeController") vexbot.bot.ai.FireEscapeController strata$fireEscape();
    @Accessor("elytraSpearController") vexbot.bot.ai.ElytraSpearController strata$elytraSpear();
    @Accessor("rocketlessElytraController") vexbot.bot.ai.RocketlessElytraController strata$rocketlessElytra();
    @Accessor("spearDashController") vexbot.bot.ai.SpearDashController strata$spearDash();
    @Accessor("riptideChaseController") vexbot.bot.ai.RiptideChaseController strata$riptideChase();
    @Accessor("pearlCatchController") vexbot.bot.ai.PearlCatchController strata$pearlCatch();
    @Accessor("cartController") vexbot.bot.ai.CartController strata$cart();
    @Accessor("swapTechniques") vexbot.bot.ai.SwapTechniques strata$swapTechniques();
    @Accessor("crossbowChargeController") vexbot.bot.ai.CrossbowChargeController strata$crossbowCharge();
    @Accessor("webDrainController") vexbot.bot.ai.WebDrainController strata$webDrain();
    @Accessor("predictionWebController") vexbot.bot.ai.PredictionWebController strata$predictionWeb();
    @Accessor("headWebController") vexbot.bot.ai.HeadWebController strata$headWeb();
    @Accessor("cobwebTrapController") vexbot.bot.ai.CobwebTrapController strata$cobwebTrap();
    @Accessor("bubbleWebController") vexbot.bot.ai.BubbleWebController strata$bubbleWeb();
    @Accessor("mendingController") vexbot.bot.ai.MendingController strata$mending();
}
