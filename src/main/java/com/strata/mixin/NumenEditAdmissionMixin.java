package com.strata.mixin;

import com.dwinovo.numen.pathing.plan.CostModel;
import com.dwinovo.numen.pathing.plan.Reason;
import com.dwinovo.numen.pathing.plan.WorldView;
import com.strata.navigation.UnstableEdits;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = CostModel.class, remap = false)
abstract class NumenEditAdmissionMixin {
    @Inject(method = "admitDig", at = @At("RETURN"), cancellable = true)
    private void strata$dig(WorldView view, BlockPos pos, BlockState current,
                            CallbackInfoReturnable<CostModel.Admission> result) {
        rejectCollapse(view, pos, Blocks.AIR.defaultBlockState(), result);
    }

    @Inject(method = "admitPlace", at = @At("RETURN"), cancellable = true)
    private void strata$place(WorldView view, BlockPos pos, BlockState current,
                              CallbackInfoReturnable<CostModel.Admission> result) {
        if (result.getReturnValue().ok()) {
            rejectCollapse(view, pos, ((CostModel) (Object) this).placing().defaultBlockState(), result);
        }
    }

    @Inject(method = "admitCatch", at = @At("RETURN"), cancellable = true)
    private void strata$plannedWaterPlacement(WorldView view, BlockPos pos, BlockState current,
                                               CallbackInfoReturnable<CostModel.Admission> result) {
        rejectCollapse(view, pos, Blocks.WATER.defaultBlockState(), result);
    }

    private static void rejectCollapse(WorldView view, BlockPos pos, BlockState replacement,
                                       CallbackInfoReturnable<CostModel.Admission> result) {
        if (result.getReturnValue().ok() && UnstableEdits.releasesGravityBlock(view, pos, replacement)) {
            result.setReturnValue(new CostModel.Admission(null, Reason.WOULD_COLLAPSE, null));
        }
    }
}
