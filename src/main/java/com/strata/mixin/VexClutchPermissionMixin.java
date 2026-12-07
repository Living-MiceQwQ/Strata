package com.strata.mixin;

import com.dwinovo.numen.api.entity.Mouse;
import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import vexbot.bot.ai.WaterBucketClutchController;

@Mixin(value = WaterBucketClutchController.class, remap = false)
abstract class VexClutchPermissionMixin {

    @Redirect(method = {"deployWater", "tickPickup"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayerGameMode;useItem(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;"))
    private InteractionResult strata$useNumenBucket(ServerPlayerGameMode gameMode, ServerPlayer player,
                                                     Level level, ItemStack stack, InteractionHand hand) {
        if (player instanceof NumenPlayer body) {
            return body.mouse().useItem() instanceof Mouse.Use.Pressed ? InteractionResult.SUCCESS : InteractionResult.PASS;
        }
        return gameMode.useItem(player, level, stack, hand);
    }
}
