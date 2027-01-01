package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.tactics.TotemDelay;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
abstract class VexTotemMixin {
    @Inject(method = "checkTotemDeathProtection", at = @At("RETURN"))
    private void strata$recordPop(CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ() && (Object)this instanceof NumenPlayer body)
            body.state(TotemDelay.class, TotemDelay::new).popped(body.level().getGameTime());
    }
}
