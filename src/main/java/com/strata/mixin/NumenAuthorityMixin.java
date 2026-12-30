package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.agent.AgentAccess;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.permissions.PermissionSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.dwinovo.numen.api.config.Authority", remap = false)
abstract class NumenAuthorityMixin {
    @Inject(method = "commandPermissions", at = @At("HEAD"), cancellable = true)
    private static void strata$grant(NumenPlayer bot, CallbackInfoReturnable<PermissionSet> result) {
        if (AgentAccess.enabled(bot)) result.setReturnValue(LevelBasedPermissionSet.OWNER);
    }
}
