package com.strata.tactics;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.EnderDragonPart;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A dragon is a living target, but the player can actually hit only its parts. */
public record DragonContact(EnderDragonPart part, Vec3 point, float distance) {
    static DragonContact find(ServerPlayer body, EnderDragon dragon) {
        Vec3 eye = body.getEyePosition();
        // Vanilla orders the parts head first. The head takes full damage.
        for (EnderDragonPart part : dragon.getSubEntities()) {
            Vec3 point = reachablePoint(part.getBoundingBox(), eye, body.entityInteractionRange());
            if (point != null && body.level().clip(new ClipContext(eye, point, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, body)).getType() == HitResult.Type.MISS) {
                return new DragonContact(part, point, (float) eye.distanceTo(point));
            }
        }
        return null;
    }

    static Vec3 reachablePoint(AABB box, Vec3 eye, double reach) {
        if (box.distanceToSqr(eye) >= reach * reach) {
            return null;
        }
        Vec3 closest = new Vec3(Math.clamp(eye.x, box.minX, box.maxX), Math.clamp(eye.y, box.minY, box.maxY),
                Math.clamp(eye.z, box.minZ, box.maxZ));
        Vec3 inside = closest.lerp(box.getCenter(), 0.001);
        return eye.distanceToSqr(inside) < reach * reach ? inside : null;
    }
}
