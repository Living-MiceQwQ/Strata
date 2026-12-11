package com.strata.mixin;

import com.dwinovo.numen.api.entity.Physics;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = Physics.class, remap = false)
abstract class NumenFallPhysicsMixin {
    @WrapWithCondition(method = "step", at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/server/level/ServerPlayer;doCheckFallDamage(DDDZ)V"))
    private static boolean strata$settleFallOnlyOnce(ServerPlayer body, double x, double y, double z, boolean grounded) {
        // Entity.move already settles and accumulates falls for server-authoritative bodies in 1.21.11.
        return !body.isLocalInstanceAuthoritative();
    }
}
