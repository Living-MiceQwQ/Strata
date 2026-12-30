package com.strata.mixin;

import com.dwinovo.numen.api.entity.Mouse;
import com.dwinovo.numen.api.permission.Action;
import com.strata.tactics.PlayerCombat;
import com.strata.tactics.SpawnerPolicy;
import com.strata.tactics.VexBodyControl;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerGameMode.class)
abstract class VexGameModePermissionMixin {
    @Shadow @Final protected ServerPlayer player;

    @Inject(method = "useItem", at = @At("HEAD"), cancellable = true)
    private void strata$checkPearlReserve(ServerPlayer actor, Level level, ItemStack stack, InteractionHand hand,
                                     CallbackInfoReturnable<InteractionResult> result) {
        if (stack.is(net.minecraft.world.item.Items.ENDER_PEARL) && VexBodyControl.active() != null
                && VexBodyControl.active().controls(actor)
                && !com.strata.tactics.TacticalSettings.maySpendTacticalPearl(actor.getInventory().countItem(net.minecraft.world.item.Items.ENDER_PEARL))) {
            result.setReturnValue(InteractionResult.FAIL);
            return;
        }
    }

    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
    private void strata$checkUse(ServerPlayer actor, Level level, ItemStack stack, InteractionHand hand,
                                 BlockHitResult hit, CallbackInfoReturnable<InteractionResult> callback) {
        VexBodyControl control = VexBodyControl.active();
        if (control == null || !control.controls(actor)) {
            return;
        }
        Action place = Mouse.placing(level, hit, stack);
        // Mouse.placing covers BlockItem but end crystals are entities on top of the clicked base.
        if (stack.is(net.minecraft.world.item.Items.END_CRYSTAL)) {
            BlockPos above = hit.getBlockPos().above();
            place = Action.place(above, level.getBlockState(above), stack.getItem());
        }
        if ((place != null && !control.allow(place))
                || !control.allow(Action.useBlock(hit.getBlockPos(), level.getBlockState(hit.getBlockPos())))) {
            callback.setReturnValue(InteractionResult.FAIL);
        }
    }

    @Inject(method = "handleBlockBreakAction", at = @At("HEAD"), cancellable = true)
    private void strata$checkDig(BlockPos pos, ServerboundPlayerActionPacket.Action action, Direction direction,
                                 int height, int sequence, CallbackInfo callback) {
        if (action != ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK && strata$deniesBreaking(pos)) {
            callback.cancel();
        }
    }

    @com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod(method = "destroyBlock")
    private boolean strata$recordTarget(BlockPos pos, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Boolean> run) {
        return player instanceof com.dwinovo.numen.api.entity.NumenPlayer b
                ? com.strata.pickup.PickupSources.breaking(b, pos, () -> run.call(pos)) : run.call(pos);
    }

    @Inject(method = "destroyBlock", at = @At("HEAD"), cancellable = true)
    private void strata$checkBreak(BlockPos pos, CallbackInfoReturnable<Boolean> callback) {
        if (strata$deniesBreaking(pos)) {
            callback.setReturnValue(false);
        }
    }

    private boolean strata$deniesBreaking(BlockPos pos) {
        if (player instanceof com.dwinovo.numen.api.entity.NumenPlayer b
                && !PlayerCombat.unrestrictedBreak(b.getUUID()) && SpawnerPolicy.protectedAt(b, pos)) return true;
        VexBodyControl control = VexBodyControl.active();
        return control != null && control.controls(player)
                && !control.allow(Action.breakBlock(pos, player.level().getBlockState(pos)));
    }
}
