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
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.dwinovo.numen.pathing.plan.Drop", remap = false)
abstract class NumenDropLandingMixin {
    @WrapOperation(method = "premise", at = @At(value = "INVOKE", ordinal = 1, remap = true,
            target = "Lcom/dwinovo/numen/pathing/plan/Strides;inWater(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean strata$rememberEditedTerrain(BlockGetter level, BlockPos to, Operation<Boolean> original,
                                                 @Share("terrain") LocalRef<BlockGetter> terrain) {
        terrain.set(level);
        return original.call(level, to);
    }

    @ModifyVariable(method = "premise", at = @At("STORE"), ordinal = 1)
    private double strata$priceFromLastSupport(double nominal, @Local(argsOnly = true) BlockPos from,
                                               @Local(ordinal = 1) BlockPos to, @Local BodyStats body,
                                               @Local(argsOnly = true) Stance start, @Local(ordinal = 1) Stance landing,
                                               @Share("terrain") LocalRef<BlockGetter> terrain) {
        BlockGetter level = terrain.get();
        double jumpHeight = Kinematics.jumpHeight(body, Semantics.jumpFactor(level, from.getX(), start.feetY(), from.getZ()));
        return PathLanding.drop(level, body.width(), jumpHeight, from, start.feetY(), to, landing.feetY(), true);
    }

    @Inject(method = "premise", at = @At(value = "INVOKE", remap = true,
            target = "Lcom/dwinovo/numen/pathing/plan/CostModel;fallDamage(Lnet/minecraft/world/level/BlockGetter;Lcom/dwinovo/numen/pathing/plan/Stance;Lnet/minecraft/core/BlockPos;DZ)I"), cancellable = true)
    private void strata$checkCurrentWater(CostModel model, WorldView view, BlockPos from, Stance start, Heading heading,
                                          CallbackInfoReturnable<Premise> callback, @Local(ordinal = 1) BlockPos to,
                                          @Local BodyStats body, @Share("terrain") LocalRef<BlockGetter> terrain) {
        BlockGetter level = terrain.get();
        FluidState fluid = level.getFluidState(to);
        if (fluid.is(FluidTags.WATER) && !PathLanding.waterReached(level, body.width(), from, start.feetY(), to,
                to.getY() + fluid.getHeight(level, to), true)) {
            callback.setReturnValue(Premise.fail(to, Reason.WRONG_DROP));
        }
    }

    @Inject(method = "premise", at = @At(value = "INVOKE", remap = true,
            target = "Lcom/dwinovo/numen/pathing/plan/Draft;catchFall(Lnet/minecraft/core/BlockPos;)Z"), cancellable = true)
    private void strata$checkCatchWater(CostModel model, WorldView view, BlockPos from, Stance start, Heading heading,
                                        CallbackInfoReturnable<Premise> callback, @Local(ordinal = 1) BlockPos to,
                                        @Local BodyStats body, @Share("terrain") LocalRef<BlockGetter> terrain) {
        double waterTop = to.getY() + Fluids.WATER.getSource(false).getOwnHeight();
        if (!PathLanding.waterReached(terrain.get(), body.width(), from, start.feetY(), to, waterTop, true)) {
            callback.setReturnValue(Premise.fail(to, Reason.TOO_FAR_TO_FALL));
        }
    }

    @WrapOperation(method = "quick", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/pathing/plan/Quick;holds(IIIDD)I"))
    private int strata$verifyLanding(Quick quick, int x, int y, int z, double cost, double ticks, Operation<Integer> original) {
        original.call(quick, x, y, z, ticks, ticks);
        return Quick.LIKELY;
    }
}
