package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.path.PathWalker;

import java.util.function.Consumer;

@Mixin(value = PathWalker.class, remap = false)
abstract class VexPathWalkerMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private static void strata$skipPatrol(ServerPlayer bot, MinecraftServer server, Consumer<Vec3> chase,
                                          CallbackInfoReturnable<Boolean> callback) {
        if (bot instanceof NumenPlayer) {
            callback.setReturnValue(false);
        }
    }
}
