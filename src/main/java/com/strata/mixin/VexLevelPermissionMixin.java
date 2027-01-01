package com.strata.mixin;

import com.dwinovo.numen.api.permission.Action;
import com.strata.tactics.VexBodyControl;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Vex sometimes operates on the level directly when opening a door or recovering a container. */
@Mixin(Level.class)
abstract class VexLevelPermissionMixin {

    @com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod(
            method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z")
    private boolean strata$checkBlockChange(BlockPos pos, BlockState next, int flags, int depth,
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<Boolean> original) {
        VexBodyControl control = VexBodyControl.active();
        Level level = (Level) (Object) this;
        if (control == null || !control.controls(level)) {
            return original.call(pos,next,flags,depth);
        }
        BlockState previous = level.getBlockState(pos);
        if (next == previous) {
            return original.call(pos,next,flags,depth);
        }
        Action action = next.isAir() ? Action.breakBlock(pos, previous)
                : next.is(previous.getBlock()) ? Action.useBlock(pos, previous)
                : Action.place(pos, previous, next.getBlock().asItem());
        if (control.protects(pos, next.isAir()) || !control.allowTerrain(action)) {
            return false;
        }
        boolean changed = original.call(pos,next,flags,depth);
        if (changed && !next.is(previous.getBlock()) && next.getBlock().asItem() instanceof net.minecraft.world.item.BlockItem
                && level.getBlockState(pos).is(next.getBlock())) control.placed(pos);
        return changed;
    }

    @Inject(method = "destroyBlock(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;I)Z",
            at = @At("HEAD"), cancellable = true)
    private void strata$checkBreak(BlockPos pos, boolean drop, Entity breaker, int depth,
                                   CallbackInfoReturnable<Boolean> callback) {
        VexBodyControl control = VexBodyControl.active();
        Level level = (Level) (Object) this;
        if (control != null && control.controls(level)
                && (control.protects(pos, true) || !control.allowTerrain(Action.breakBlock(pos, level.getBlockState(pos))))) {
            callback.setReturnValue(false);
        }
    }
}
