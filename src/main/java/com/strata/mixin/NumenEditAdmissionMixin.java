package com.strata.mixin;

import com.dwinovo.numen.pathing.plan.*;
import com.strata.navigation.ThreatField;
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
    @Inject(method = "of", at = @At("RETURN"))
    private static void strata$capture(CallbackInfoReturnable<CostModel> result,
            @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) Threats threats) {
        if (threats instanceof ThreatField.Port port) ThreatField.MODELS.put(result.getReturnValue(), port.snapshot());
    }

    @Inject(method = {"withSpec","withTerrain","withPlacing","searching"}, at = @At("RETURN"))
    private void strata$copy(CallbackInfoReturnable<CostModel> result) {
        var field = ThreatField.MODELS.get((CostModel)(Object)this);
        if (field != null) ThreatField.MODELS.put(result.getReturnValue(), field);
    }

    @Inject(method = "admitDig", at = @At("RETURN"), cancellable = true)
    private void strata$dig(WorldView view, BlockPos pos, BlockState current,
                            CallbackInfoReturnable<CostModel.Admission> result) {
        if (current.is(Blocks.SPAWNER) || current.is(Blocks.TRIAL_SPAWNER)) {
            result.setReturnValue(new CostModel.Admission(null, Reason.EXCLUDED, null));
            return;
        }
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
