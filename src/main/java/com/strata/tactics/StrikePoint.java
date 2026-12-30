package com.strata.tactics;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Tests exposed surfaces, not just an entity's eye. Dragon parts use DragonContact. */
public final class StrikePoint {
    private StrikePoint() {}
    private static final double[] HEIGHTS = {.5, .15, .85, .035, .965};
    public static Vec3 melee(ServerPlayer b, Entity e) {
        if (e instanceof EnderDragon) return null;
        return find(b,b.getEyePosition(),e.getBoundingBox(),b.entityInteractionRange());
    }

    public static boolean visible(ServerPlayer b, Entity e) {
        return b.hasLineOfSight(e) || !(e instanceof EnderDragon)
                && find(b,b.getEyePosition(),e.getBoundingBox(),64) != null;
    }

    public static Vec3 find(ServerPlayer b, Vec3 eye, AABB box, double range) {
        Vec3 nearest = DragonContact.reachablePoint(box,eye,range);
        if (nearest == null) return null;
        if (clear(b,eye,nearest)) return nearest;
        Vec3 center = box.getCenter();
        for (double fraction : HEIGHTS) {
            double y = box.minY + fraction * box.getYsize();
            for (int side = 0; side < 5; side++) {
                double x = side == 0 ? center.x : side < 3 ? box.minX+.01 : box.maxX-.01;
                double z = side == 0 ? center.z : (side & 1) == 0 ? box.minZ+.01 : box.maxZ-.01;
                Vec3 p = new Vec3(x,y,z);
                Vec3 surface = box.clip(eye,p).orElse(p).lerp(p,.001);
                if (surface.distanceToSqr(eye) < range*range && clear(b,eye,surface)) return surface;
            }
        }
        return null;
    }

    static boolean clear(ServerPlayer b, Vec3 eye, Vec3 point) {
        return b.level().clip(new ClipContext(eye,point,ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,b)).getType() == HitResult.Type.MISS;
    }
}
