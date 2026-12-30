package com.strata.mixin;

import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.tools.perception.ScanApi;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.strata.StrataMod;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragonPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(targets = "com.dwinovo.numen.tools.perception.ScanApi", remap = false)
abstract class NumenDragonScanMixin {
    @Unique
    private static final double STRATA$MAX_ENTITY_RADIUS = 256.0d;

    @ModifyConstant(method = "entities", constant = @Constant(doubleValue = 64.0d))
    private static double strata$expandEntityRadius(double original) {
        return STRATA$MAX_ENTITY_RADIUS;
    }

    @Inject(method = "entities", at = @At("HEAD"))
    private static void strata$warnIfLimited(ServerCall call, ScanApi.Entities args,
                                             CallbackInfoReturnable<List<?>> ci) {
        double requested = args.radius().orElse(24.0d);
        var server = call.her().level().getServer();
        int simBlocks = server == null ? 128 : server.getPlayerList().getSimulationDistance() * 16;
        if (requested > STRATA$MAX_ENTITY_RADIUS || requested > simBlocks) {
            StrataMod.LOG.info(
                    "[strata-scan] entities requested={} capped={} simDistanceBlocks={} (loaded chunks only)",
                    requested, Math.min(requested, STRATA$MAX_ENTITY_RADIUS), simBlocks);
        }
    }

    @ModifyExpressionValue(method = "entities", at = @At(value = "INVOKE", remap = true,
            target = "Lcom/dwinovo/numen/api/sdk/NearbyEntities;within(Lnet/minecraft/world/entity/Entity;DLjava/lang/Class;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private static List<Entity> strata$scanDragonOnce(List<Entity> entities) {
        return entities.stream()
                .map(entity -> entity instanceof EnderDragonPart part ? part.parentMob : entity)
                .filter(Entity::isAlive)
                .distinct()
                .toList();
    }
}
