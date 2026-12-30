package com.strata.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragonPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** Deduplicates multi-part bosses (e.g. EnderDragon's 7 hitboxes) into one entry in &lt;nearby&gt;. */
@Mixin(targets = "com.dwinovo.numen.api.agent.request.Nearby", remap = false)
abstract class NumenNearbyMixin {
    @ModifyExpressionValue(method = "of", at = @At(value = "INVOKE", remap = true,
            target = "Lcom/dwinovo/numen/api/sdk/NearbyEntities;within(Lnet/minecraft/world/entity/Entity;DLjava/lang/Class;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private static List<Entity> strata$mergeMultipartBosses(List<Entity> entities) {
        return entities.stream()
                .map(entity -> entity instanceof EnderDragonPart part ? part.parentMob : entity)
                .filter(Entity::isAlive)
                .distinct()
                .toList();
    }
}
