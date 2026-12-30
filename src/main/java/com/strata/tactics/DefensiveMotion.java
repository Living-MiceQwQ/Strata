package com.strata.tactics;

import com.dwinovo.numen.api.entity.Controls.Key;
import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Forecasts the footprint under the current inputs or after releasing the movement keys. */
final class DefensiveMotion {
    private DefensiveMotion() {}

    static AABB[] predict(NumenPlayer body, int ticks, boolean brake) {
        return predict(body, ticks, brake, false);
    }

    static AABB[] predict(NumenPlayer body, int ticks, boolean brake, boolean requireLoaded) {
        AABB[] boxes = new AABB[ticks + 1];
        boxes[0] = body.getBoundingBox();
        Vec3 velocity = body.getDeltaMovement();
        Entity vehicle = body.getVehicle();
        if (vehicle != null) {
            for (int i = 1; i <= ticks; i++) {
                boxes[i] = boxes[0].move(vehicle.getDeltaMovement().scale(i));
            }
            return boxes;
        }

        Level level = body.level();
        boolean ground = body.onGround();
        boolean water = body.isInWater();
        double gravity = body.isNoGravity() ? 0 : body.getGravity();
        if (body.hasEffect(MobEffects.SLOW_FALLING) && velocity.y < 0) {
            gravity = Math.min(0.01, gravity);
        }
        Vec3 input = brake ? Vec3.ZERO : input(body);
        double speed = body.getAttributeValue(Attributes.MOVEMENT_SPEED);
        for (int i = 1; i <= ticks; i++) {
            AABB box = boxes[i - 1];
            Vec3 feet = feet(box);
            float friction = level.getBlockState(BlockPos.containing(feet.add(0, -0.5000001, 0))).getBlock().getFriction();
            double acceleration = water ? 0.02 : ground ? speed * 0.21600002 / (friction * friction * friction)
                    : body.isSprinting() ? 0.026 : 0.02;
            Vec3 step = velocity.add(input.scale(acceleration));
            if (i == 1 && ground && !brake && body.controls().held(Key.JUMP)) {
                var boost = body.getEffect(MobEffects.JUMP_BOOST);
                double power = body.getAttributeValue(Attributes.JUMP_STRENGTH)
                        + (boost == null ? 0 : .1 * (1 + boost.getAmplifier()));
                step = new Vec3(step.x, Math.max(step.y, power), step.z);
                if (body.isSprinting() || body.controls().held(Key.SPRINT))
                    step = step.add(Vec3.directionFromRotation(0, body.getYRot()).scale(.2));
            }
            AABB swept = box.expandTowards(step);
            if (!loaded(level, new Vec3(swept.minX, swept.minY, swept.minZ), new Vec3(swept.maxX, swept.maxY, swept.maxZ))) {
                if (requireLoaded) return null;
                for (int j = i; j <= ticks; j++) {
                    boxes[j] = box;
                }
                break;
            }
            Vec3 moved = Entity.collideBoundingBox(body, step, box, level, List.of());
            boxes[i] = box.move(moved);
            ground = step.y < 0 ? moved.y != step.y : ground && step.y == 0;
            double drag = water ? 0.8 : ground ? 0.91 * friction : 0.91;
            velocity = new Vec3(moved.x == step.x ? moved.x * drag : 0,
                    ((moved.y == step.y ? moved.y : 0) - gravity) * (water ? 0.8 : 0.98),
                    moved.z == step.z ? moved.z * drag : 0);
        }
        return boxes;
    }

    private static Vec3 input(NumenPlayer body) {
        var keys = body.controls();
        int forward = (keys.held(Key.FORWARD) ? 1 : 0) - (keys.held(Key.BACK) ? 1 : 0);
        int left = (keys.held(Key.LEFT) ? 1 : 0) - (keys.held(Key.RIGHT) ? 1 : 0);
        Vec3 heading = Vec3.directionFromRotation(0, body.getYRot());
        double slow = body.isUsingItem() ? 0.2 : 1;
        if (body.isCrouching() || body.isVisuallyCrawling()) {
            slow *= body.getAttributeValue(Attributes.SNEAKING_SPEED);
        }
        return heading.scale(forward).add(heading.z * left, 0, -heading.x * left).normalize().scale(slow);
    }

    static Vec3 feet(AABB box) {
        return new Vec3((box.minX + box.maxX) / 2, box.minY, (box.minZ + box.maxZ) / 2);
    }

    static Vec3 horizontal(Vec3 vector) {
        return new Vec3(vector.x, 0, vector.z);
    }

    static boolean loaded(Level level, Vec3 from, Vec3 to) {
        int maxX = SectionPos.posToSectionCoord(Math.max(from.x, to.x));
        int maxZ = SectionPos.posToSectionCoord(Math.max(from.z, to.z));
        for (int x = SectionPos.posToSectionCoord(Math.min(from.x, to.x)); x <= maxX; x++) {
            for (int z = SectionPos.posToSectionCoord(Math.min(from.z, to.z)); z <= maxZ; z++) {
                if (!level.getChunkSource().hasChunk(x, z)) {
                    return false;
                }
            }
        }
        return true;
    }
}
