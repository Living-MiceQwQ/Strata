package com.strata.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragonPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(targets = "com.dwinovo.numen.tools.perception.ScanApi", remap = false)
abstract class NumenDragonScanMixin {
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
