package com.strata.mixin;

import com.dwinovo.numen.api.entity.Mouse;
import com.dwinovo.numen.api.permission.Action;
import com.strata.tactics.PlayerCombat;
import com.strata.survival.GearDurability;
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
        if (GearDurability.protectedItem(actor, stack)) {
            result.setReturnValue(InteractionResult.FAIL);
            return;
        }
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
        if (GearDurability.protectedItem(actor, stack)) {
            callback.setReturnValue(InteractionResult.FAIL);
            return;
        }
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
        if ((place != null && !control.allowTerrain(place))
                || !control.allowTerrain(Action.useBlock(hit.getBlockPos(), level.getBlockState(hit.getBlockPos())))) {
            callback.setReturnValue(InteractionResult.FAIL);
        }
    }

    @org.spongepowered.asm.mixin.Unique private BlockPos strata$nativeDig;
    @org.spongepowered.asm.mixin.Unique private com.strata.tactics.VexOrderTask strata$digOrder;

    @Inject(method = "handleBlockBreakAction", at = @At("HEAD"), cancellable = true)
    private void strata$checkDig(BlockPos pos, ServerboundPlayerActionPacket.Action action, Direction direction,
                                 int height, int sequence, CallbackInfo callback) {
        if (action == ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK) {
            strata$nativeDig = null;
            strata$digOrder = null;
            return;
        }
        var control = VexBodyControl.active();
        if (action == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK) {
            strata$nativeDig = control != null && control.controls(player) ? pos.immutable() : null;
            strata$digOrder = strata$nativeDig != null && player instanceof com.dwinovo.numen.api.entity.NumenPlayer body
                    ? com.strata.tactics.VexOrderTask.attackOwner(body) : null;
        }
        if (strata$deniesBreaking(pos)) callback.cancel();
    }

    @com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod(method = "destroyBlock")
    private boolean strata$recordTarget(BlockPos pos, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Boolean> run) {
        if (!(player instanceof com.dwinovo.numen.api.entity.NumenPlayer b)) return run.call(pos);
        boolean nativeDig = pos.equals(strata$nativeDig);
        boolean changed = com.strata.pickup.PickupSources.breaking(b, pos, () -> run.call(pos));
        if (nativeDig) {
            strata$nativeDig = null;
            strata$digOrder = null;
            if (changed) com.strata.tactics.VexOrderTask.edited(b, pos, true);
        }
        return changed;
    }

    @Inject(method = "destroyBlock", at = @At("HEAD"), cancellable = true)
    private void strata$checkBreak(BlockPos pos, CallbackInfoReturnable<Boolean> callback) {
        if (strata$deniesBreaking(pos)) {
            callback.setReturnValue(false);
        }
    }

    private boolean strata$deniesBreaking(BlockPos pos) {
        if (GearDurability.protectedItem(player, player.getMainHandItem())) return true;
        if (player instanceof com.dwinovo.numen.api.entity.NumenPlayer b
                && !PlayerCombat.unrestrictedBreak(b.getUUID()) && SpawnerPolicy.protectedAt(b, pos)) return true;
        VexBodyControl control = VexBodyControl.active();
        if (pos.equals(strata$nativeDig) && player instanceof com.dwinovo.numen.api.entity.NumenPlayer body)
            return strata$digOrder != com.strata.tactics.VexOrderTask.attackOwner(body)
                    || strata$digOrder == null && (control == null || !control.controls(body))
                    || !com.dwinovo.numen.api.permission.Permission.judge(body, Action.breakBlock(pos, player.level().getBlockState(pos))).allowed();
        return control != null && control.controls(player)
                && !control.allowTerrain(Action.breakBlock(pos, player.level().getBlockState(pos)));
    }
}
