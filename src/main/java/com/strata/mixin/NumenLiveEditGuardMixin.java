package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.pathing.drive.Blockage;
import com.dwinovo.numen.pathing.plan.Edit;
import com.dwinovo.numen.pathing.plan.MoveKind;
import com.dwinovo.numen.pathing.plan.Reason;
import com.llamalad7.mixinextras.sugar.Local;
import com.strata.navigation.NumenBlockedEdit;
import com.strata.navigation.UnstableEdits;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.dwinovo.numen.pathing.drive.Work", remap = false)
abstract class NumenLiveEditGuardMixin {
    @Shadow @Final private MoveKind move;

    @Inject(method = "dig", at = @At(value = "INVOKE", remap = true,
            target = "Lcom/dwinovo/numen/pathing/plan/Edit$Dig;pos()Lnet/minecraft/core/BlockPos;"), cancellable = true)
    private void strata$guardDig(Edit.Dig edit, CallbackInfoReturnable<Object> result, @Local ServerPlayer body) {
        if (body instanceof NumenPlayer companion) {
            BlockPos pos = edit.pos();
            boolean underfoot = body.onGround() && pos.equals(body.getOnPos());
            if ((underfoot && UnstableEdits.bearsStalactite(body.level(), pos))
                    || UnstableEdits.releasesGravityBlock(body.level(), pos, Blocks.AIR.defaultBlockState())) {
                companion.mouse().release();
                result.setReturnValue(strata$blocked(companion, pos));
            }
        }
    }

    @Inject(method = "place", at = @At(value = "INVOKE", remap = true,
            target = "Lcom/dwinovo/numen/pathing/plan/Edit$Place;pos()Lnet/minecraft/core/BlockPos;"), cancellable = true)
    private void strata$guardPlace(Edit.Place edit, CallbackInfoReturnable<Object> result, @Local ServerPlayer body) {
        if (body instanceof NumenPlayer companion
                && UnstableEdits.releasesGravityBlock(body.level(), edit.pos(), edit.block().defaultBlockState())) {
            result.setReturnValue(strata$blocked(companion, edit.pos()));
        }
    }

    @Inject(method = "pour", at = @At(value = "INVOKE", remap = true,
            target = "Lcom/dwinovo/numen/pathing/plan/Edit$Catch;pos()Lnet/minecraft/core/BlockPos;"), cancellable = true)
    private void strata$guardPlannedPour(Edit.Catch edit, CallbackInfoReturnable<Object> result, @Local ServerPlayer body) {
        if (body instanceof NumenPlayer companion
                && UnstableEdits.releasesGravityBlock(body.level(), edit.pos(), Blocks.WATER.defaultBlockState())) {
            result.setReturnValue(strata$blocked(companion, edit.pos()));
        }
    }

    @Inject(method = "scoop", at = @At(value = "INVOKE", remap = true,
            target = "Lcom/dwinovo/numen/pathing/plan/Edit$Catch;pos()Lnet/minecraft/core/BlockPos;"), cancellable = true)
    private void strata$guardPlannedScoop(Edit.Catch edit, CallbackInfoReturnable<Object> result, @Local ServerPlayer body) {
        if (body instanceof NumenPlayer companion && body.level().getBlockState(edit.pos()).is(Blocks.WATER)
                && UnstableEdits.releasesGravityBlock(body.level(), edit.pos(), Blocks.AIR.defaultBlockState())) {
            result.setReturnValue(strata$blocked(companion, edit.pos()));
        }
    }

    private Object strata$blocked(NumenPlayer body, BlockPos pos) {
        BlockState state = body.level().getBlockState(pos);
        return NumenBlockedEdit.of(new Blockage(pos, state, move, Reason.WOULD_COLLAPSE, null));
    }
}
