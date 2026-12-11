package com.strata.mixin;

import com.dwinovo.numen.pathing.plan.BodySnapshot;
import com.strata.navigation.UnstableEdits;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = BodySnapshot.class, remap = false)
abstract class NumenDripstoneLandingMixin {
    @Inject(method = "fallDamage", at = @At("HEAD"), cancellable = true)
    private void strata$vanillaStalagmiteDamage(double height, BlockState onto, CallbackInfoReturnable<Integer> result) {
        BodySnapshot body = (BodySnapshot) (Object) this;
        if (!body.creative() && UnstableEdits.isStalagmiteTip(onto)) {
            result.setReturnValue(UnstableEdits.stalagmiteDamage(height, body.safeFallDistance(), body.fallDamageMultiplier()));
        }
    }
}
