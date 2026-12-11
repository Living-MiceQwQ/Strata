package com.strata.mixin;

import com.dwinovo.numen.pathing.plan.CostModel;
import com.dwinovo.numen.pathing.plan.Heading;
import com.dwinovo.numen.pathing.plan.Premise;
import com.dwinovo.numen.pathing.plan.Quick;
import com.dwinovo.numen.pathing.plan.Reason;
import com.dwinovo.numen.pathing.plan.Stance;
import com.dwinovo.numen.pathing.plan.WorldView;
import com.dwinovo.numen.pathing.world.BodyStats;
import com.dwinovo.numen.pathing.world.Kinematics;
import com.dwinovo.numen.pathing.world.Semantics;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.strata.navigation.PathLanding;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.dwinovo.numen.pathing.plan.Diagonal", remap = false)
abstract class NumenDiagonalLandingMixin {
    @WrapOperation(method = "premise", at = @At(value = "INVOKE", remap = true,
            target = "Lcom/dwinovo/numen/pathing/plan/Strides;inWater(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean strata$rememberEditedTerrain(BlockGetter level, BlockPos to, Operation<Boolean> original,
                                                 @Share("terrain") LocalRef<BlockGetter> terrain) {
        terrain.set(level);
        return original.call(level, to);
    }

    @ModifyVariable(method = "premise", at = @At("STORE"), ordinal = 4)
    private double strata$priceFromCornerSupport(double nominal, @Local(argsOnly = true) BlockPos from,
                                                 @Local(ordinal = 1) BlockPos to, @Local BodyStats body,
                                                 @Local(argsOnly = true) Stance start, @Local(ordinal = 1) Stance landing,
                                                 @Share("terrain") LocalRef<BlockGetter> terrain) {
        BlockGetter level = terrain.get();
        double jumpHeight = Kinematics.jumpHeight(body, Semantics.jumpFactor(level, from.getX(), start.feetY(), from.getZ()));
        return PathLanding.drop(level, body.width(), jumpHeight, from, start.feetY(), to, landing.feetY(), false);
    }

    @Inject(method = "premise", at = @At(value = "INVOKE", remap = true,
            target = "Lcom/dwinovo/numen/pathing/plan/CostModel;fallDamage(Lnet/minecraft/world/level/BlockGetter;Lcom/dwinovo/numen/pathing/plan/Stance;Lnet/minecraft/core/BlockPos;DZ)I"), cancellable = true)
    private void strata$checkCornerWater(CostModel model, WorldView view, BlockPos from, Stance start, Heading heading,
                                         CallbackInfoReturnable<Premise> callback, @Local(ordinal = 1) BlockPos to,
                                         @Local BodyStats body, @Local(ordinal = 4) double drop,
                                         @Share("terrain") LocalRef<BlockGetter> terrain) {
        BlockGetter level = terrain.get();
        FluidState fluid = level.getFluidState(to);
        if (drop > 0.5 && fluid.is(FluidTags.WATER) && !PathLanding.waterReached(level, body.width(), from, start.feetY(), to,
                to.getY() + fluid.getHeight(level, to), false)) {
            callback.setReturnValue(Premise.fail(to, Reason.WRONG_DROP));
        }
    }

    @ModifyExpressionValue(method = "quick", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/pathing/plan/Quick;holds(IIIDD)I"))
    private int strata$verifyCornerJump(int result, @Local(ordinal = 1) boolean step) {
        return step ? Quick.LIKELY : result;
    }
}
