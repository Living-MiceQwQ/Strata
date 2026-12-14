package com.strata.mixin;

import com.dwinovo.numen.pathing.plan.CostModel;
import com.dwinovo.numen.pathing.plan.Reason;
import com.dwinovo.numen.pathing.plan.WorldView;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.strata.navigation.WetPassage;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "com.dwinovo.numen.pathing.plan.Draft", remap = false)
abstract class NumenSealDraftMixin {
    @Shadow abstract boolean placeInSight(BlockPos pos, int bx, double feetY, int bz);

    @WrapOperation(method = "cut", at = @At(value = "INVOKE", remap = true,
            target = "Lcom/dwinovo/numen/pathing/plan/CostModel;admitDig(Lcom/dwinovo/numen/pathing/plan/WorldView;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lcom/dwinovo/numen/pathing/plan/CostModel$Admission;"))
    private CostModel.Admission strata$sealBeforeDig(CostModel model, WorldView view, BlockPos pos, BlockState state,
            Operation<CostModel.Admission> dig, BlockPos target, int x, double y, int z, boolean grounded) {
        var answer = dig.call(model, view, pos, state);
        if (answer.refused() != Reason.WOULD_FLOOD || !model.spec().place() || model.placing() == null) {
            return answer;
        }
        var inlets = WetPassage.inlets(pos, view::getBlockState);
        if (inlets.isEmpty()) return answer;
        for (BlockPos inlet : inlets) {
            // A failed draft is discarded by Numen. Nothing here changes the live world.
            if (!placeInSight(inlet, x, y, z)) return answer;
        }
        return dig.call(model, view, pos, state);
    }
}
