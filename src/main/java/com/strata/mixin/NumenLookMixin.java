package com.strata.mixin;

import com.dwinovo.numen.api.entity.*;
import com.strata.tactics.GazeGuard;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import java.util.List;

@Mixin(value = Look.class, remap = false)
abstract class NumenLookMixin {
    @Shadow @Final private ServerPlayer body;

    @Inject(method = "digPoints", at = @At("RETURN"), cancellable = true)
    private void strata$alternatives(CallbackInfoReturnable<List<Vec3>> result) {
        if (!(body instanceof NumenPlayer player) || player.isCreative() || player.isSpectator() || result.getReturnValue().isEmpty())
            return;
        var guard = GazeGuard.of(player);
        var safe = result.getReturnValue()
                           .stream()
                           .filter(p -> !guard.unsafe(player, p.subtract(player.getEyePosition()).normalize()))
                           .toList();
        if (safe.isEmpty())
            guard.blocked(player);
        result.setReturnValue(safe);
    }

    @Inject(method = {"at", "turn", "steer"}, at = @At("RETURN"))
    private void strata$avoid(CallbackInfo ci) {
        if (body instanceof NumenPlayer player && !player.isCreative() && !player.isSpectator())
            GazeGuard.of(player).adjust(player, ci.getId().equals("at"));
    }
}
