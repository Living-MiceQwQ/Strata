package com.strata.mixin;

import com.dwinovo.numen.pathing.plan.CostModel;
import com.dwinovo.numen.pathing.world.Semantics;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.strata.navigation.PortalTravel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "com.dwinovo.numen.pathing.plan.Contact", remap = false)
abstract class NumenPortalContactMixin {
    @WrapOperation(method = "admit", at = @At(value = "INVOKE", remap = true,
            target = "Lcom/dwinovo/numen/pathing/world/Semantics;mask(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)I"))
    private int strata$checkDestination(BlockGetter view, BlockPos pos, Operation<Integer> original,
                                         @Local(argsOnly = true) CostModel model) {
        int mask = original.call(view, pos);
        if ((mask & Semantics.bit(Semantics.Kind.HAZARD)) == 0) return mask;
        return PortalTravel.mask(model.spec(), view.getBlockState(pos).getBlock(), mask);
    }
}
