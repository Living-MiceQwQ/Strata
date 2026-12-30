package com.strata.mixin;

import com.dwinovo.numen.api.entity.Companions;
import com.dwinovo.numen.api.entity.SummonSetup;
import com.llamalad7.mixinextras.sugar.Local;
import com.strata.api.Birth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Desc;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(value = Companions.class, remap = false)
abstract class CompanionBirthMixin {
    @ModifyArgs(method = "summonFor", at = @At(value = "INVOKE",
            desc = @Desc(value = "summon", owner = Companions.class, args = {
                    net.minecraft.server.MinecraftServer.class, java.util.UUID.class, String.class,
                    net.minecraft.server.level.ServerLevel.class, net.minecraft.world.phys.Vec3.class,
                    java.util.function.Consumer.class})))
    private static void strata$caller(Args args, @Local(argsOnly = true) SummonSetup setup) {
        var birth = Birth.forSetup(setup);
        if (birth != null) {
            args.set(3, birth.level());
            args.set(4, birth.feet());
        }
    }
}
