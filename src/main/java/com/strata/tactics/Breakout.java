package com.strata.tactics;

import com.dwinovo.numen.api.entity.Controls.Key;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.navigation.ThreatField;
import com.strata.navigation.SurvivalPolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import java.util.List;

/** Short horizon steering. Never changes blocks, never takes over from an emergency reflex. */
public final class Breakout {
    private Vec3 heading, anchor, failedHeading;
    private long avoidUntil;
    private long stalledAt;
    private double lastDanger;
    private boolean jumping;

    public void resume(NumenPlayer body) {
        if (heading == null) return;
        body.look().faceToward(body.getX()+heading.x, body.getZ()+heading.z);
        body.controls().press(Key.FORWARD);
        if (jumping && body.onGround()) body.controls().press(Key.JUMP);
        if (!body.isUsingItem() && body.getFoodData().getFoodLevel() > 6) body.controls().press(Key.SPRINT);
    }

    public boolean move(NumenPlayer body, LivingEntity enemy) {
        if (body.isInWater() || body.isPassenger() || body.isFallFlying() || body.isInLava() || body.onClimbable()
                || !body.onGround() && heading == null)
            return false;
        long now = body.level().getGameTime();
        Vec3 origin = body.position();
        ThreatField field = ThreatField.sample(body);
        double danger = field.danger(body.level(), origin.x, origin.y, origin.z, 0, List.of());
        if (anchor == null || now - stalledAt > 10 || anchor.distanceToSqr(origin) > 0.36
                || danger < lastDanger - 0.5) {
            stalledAt = now;
            anchor = origin;
            lastDanger = danger;
        } else if (now - stalledAt >= 10) {
            failedHeading = heading;
            avoidUntil = now + 40;
            body.controls().stop();
            body.controls().release(Key.JUMP);
            body.controls().release(Key.SPRINT);
            anchor = heading = null;
            return false;
        }
        Vec3 velocity = body.getDeltaMovement().multiply(1, 0, 1);
        double speed = body.isUsingItem() ? 0.055 : body.getFoodData().getFoodLevel() > 6 ? 0.28 : 0.21;
        Vec3 best = null;
        double value = Double.NEGATIVE_INFINITY;
        boolean jump = false;
        long start = System.nanoTime();
        for (int i = 0; i < 17; i++) {
            double a = i * Math.PI / 8;
            Vec3 dir = i == 16 ? velocity.normalize() : new Vec3(Math.cos(a), 0, Math.sin(a));
            if (dir.lengthSqr() < 0.9)
                continue;
            double score = heading == null ? 0 : 0.45 * heading.dot(dir);
            if (failedHeading != null && now < avoidUntil && failedHeading.dot(dir) > 0.8)
                score -= 4;
            double height = 0;
            boolean up = false;
            int clear = 0;
            for (int t = 1; t <= 20; t++) {
                Vec3 offset = dir.scale(speed * t).add(velocity.scale(Math.min(t, 2) * 0.35));
                Vec3 pt = origin.add(offset).add(0, height, 0);
                if (!DefensiveMotion.loaded(body.level(), origin, pt))
                    break;
                var box = body.getBoundingBox().move(offset).move(0, height, 0);
                if (!body.level().noCollision(body, box)) {
                    if (height != 0 || !body.level().noCollision(body, box.move(0, 1, 0))
                            || !body.level().noCollision(body, body.getBoundingBox().move(0, 1, 0)))
                        break;
                    height = 1;
                    up = t <= 5;
                    pt = pt.add(0, 1, 0);
                    box = box.move(0, 1, 0);
                }
                if (body.level().noCollision(body, box.move(0, -1.5, 0))
                        || body.level().getFluidState(BlockPos.containing(pt)).is(FluidTags.LAVA)
                        || body.level().getFluidState(BlockPos.containing(pt.add(0, -0.5, 0))).is(FluidTags.LAVA))
                    break;
                var floor = BlockPos.containing(pt.add(0, -0.2, 0));
                if (body.level().getBlockState(floor).is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK)
                        || body.level().getBlockState(BlockPos.containing(pt)).is(net.minecraft.tags.BlockTags.FIRE))
                    break;
                clear = t;
                if (t == 5 || t == 10 || t == 20) {
                    double hit = field.danger(body.level(), pt.x, pt.y, pt.z, t, List.of());
                    if (hit > danger + 2 && t == 5) {
                        clear = 0;
                        break;
                    }
                    score += (danger - hit) * (t == 5 ? 2 : 1);
                }
                if (t == 5 && ThreatField.overBudget(body, start))
                    break;
            }
            if (clear < 5)
                continue;
            double gain = origin.add(dir.scale(speed * clear)).distanceTo(enemy.position())
                    - origin.distanceTo(enemy.position());
            score += gain + clear * 0.06;
            if (score > value && (gain > 0 || score > 1)) {
                value = score;
                best = dir;
                jump = up;
            }
        }
        ThreatField.charge(body, start);
        if (best == null) {
            body.controls().stop();
            body.controls().release(Key.SPRINT);
            body.controls().release(Key.JUMP);
            return false;
        }
        jumping = jump;
        heading = best;
        body.controls().releaseAll();
        body.look().faceToward(origin.x + best.x, origin.z + best.z);
        body.controls().press(Key.FORWARD);
        if (jump && body.onGround())
            body.controls().press(Key.JUMP);
        if (!body.isUsingItem() && body.getFoodData().getFoodLevel() > 6)
            body.controls().press(Key.SPRINT);
        return true;
    }
}
