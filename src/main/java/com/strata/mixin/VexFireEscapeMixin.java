package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.bot.ai.FireEscapeController;

@Mixin(value = FireEscapeController.class, remap = false)
abstract class VexFireEscapeMixin {
    @Shadow @Final private ServerPlayer bot;
    @Shadow private boolean active;

    // Native code discards setBlock's result and changes the bucket even on a refused edit.
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "tick", at = @At(
            value = "INVOKE", remap = true, target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
    private boolean strata$place(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos,
            net.minecraft.world.level.block.state.BlockState state, int flags,
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<Boolean> original,
            @com.llamalad7.mixinextras.sugar.Cancellable CallbackInfoReturnable<Boolean> ci) {
        boolean ok = (!(bot instanceof NumenPlayer) || !level.environmentAttributes().getValue(
                net.minecraft.world.attribute.EnvironmentAttributes.WATER_EVAPORATES, pos))
                && original.call(level, pos, state, flags);
        if (!ok && bot instanceof NumenPlayer) ci.setReturnValue(false);
        return ok;
    }

    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "collectWater", at = @At(
            value = "INVOKE", remap = true, target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
    private boolean strata$collect(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos,
            net.minecraft.world.level.block.state.BlockState state, int flags,
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<Boolean> original,
            @com.llamalad7.mixinextras.sugar.Cancellable org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        boolean ok = original.call(level, pos, state, flags);
        if (!ok && bot instanceof NumenPlayer) {
            active = false;
            ci.cancel();
        }
        return ok;
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void strata$useBodyFireReflex(CallbackInfoReturnable<Boolean> callback) {
        var control = com.strata.tactics.VexBodyControl.active();
        if (bot instanceof NumenPlayer && (control == null || !control.controls(bot) || !control.inCombat())) {
            callback.setReturnValue(false);
        }
    }
}
