package com.strata.mixin;

import com.dwinovo.numen.pathing.plan.Reason;
import com.strata.navigation.UnstableEdits;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.dwinovo.numen.pathing.plan.Draft", remap = false)
abstract class NumenDraftSupportMixin {
    @Shadow abstract boolean fail(BlockPos cell, Reason reason);

    @Inject(method = "cut", at = @At("HEAD"), cancellable = true)
    private void strata$preserveDripstoneSupport(BlockPos pos, int x, double feetY, int z, boolean grounded,
                                                 CallbackInfoReturnable<Boolean> result) {
        if (grounded && pos.equals(BlockPos.containing(x, feetY - 1.0E-5, z))
                && UnstableEdits.bearsStalactite((BlockGetter) (Object) this, pos)) {
            result.setReturnValue(fail(pos, Reason.WOULD_COLLAPSE));
        }
    }
}
