package com.strata.mixin;

import com.dwinovo.numen.api.entity.Controls;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.llamalad7.mixinextras.sugar.Local;
import com.strata.navigation.WaterTravel;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(Entity.class)
abstract class NumenWaterCurrentMixin {
    @ModifyArg(method = "updateFluidHeightAndDoFluidPushing", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;setDeltaMovement(Lnet/minecraft/world/phys/Vec3;)V"))
    private Vec3 strata$holdStation(Vec3 pushed, @Local(argsOnly = true) TagKey<Fluid> fluid) {
        if (!((Object) this instanceof NumenPlayer body) || body.isPassenger()) {
            return pushed;
        }
        Controls keys = body.controls();
        boolean moving = keys.held(Controls.Key.FORWARD) || keys.held(Controls.Key.BACK)
                || keys.held(Controls.Key.LEFT) || keys.held(Controls.Key.RIGHT);
        return WaterTravel.motion(body.getDeltaMovement(), pushed, fluid == FluidTags.WATER, moving);
    }
}
