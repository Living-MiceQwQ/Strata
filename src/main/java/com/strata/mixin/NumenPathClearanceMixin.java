package com.strata.mixin;

import com.dwinovo.numen.api.entity.BodyAction;
import com.dwinovo.numen.api.entity.Mouse;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.navigation.ClearanceTools;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "com.dwinovo.numen.pathing.drive.Rig", remap = false)
abstract class NumenPathClearanceMixin {
    @Shadow @Final private ServerPlayer entity;

    @Shadow abstract void act(BodyAction action);

    @Redirect(method = "dig", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/api/entity/Mouse;dig()Lcom/dwinovo/numen/api/entity/Mouse$Strike;"))
    private Mouse.Strike strata$checkClearanceTool(Mouse mouse) {
        if (entity instanceof NumenPlayer body && !mouse.stopSent()
                && mouse.pick() instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            return ClearanceTools.dig(body, hit.getBlockPos(), this::act, mouse::dig);
        }
        return mouse.dig();
    }
}
