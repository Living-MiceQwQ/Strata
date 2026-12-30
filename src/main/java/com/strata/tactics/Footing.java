package com.strata.tactics;

import com.dwinovo.numen.api.entity.Controls.Key;
import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import com.strata.body.BodySchedule;

public final class Footing {
    // Preserve native combat steering unless the next ground step leads into a deep drop or lava.
    public static void guardCliff(NumenPlayer b) {
        if (!b.onGround() || b.isInWater() || b.isInLava() || b.onClimbable() || b.isPassenger()
                || b.isFallFlying() || b.getAbilities().flying || b.controls().held(Key.JUMP)) return;
        var delta=b.getDeltaMovement().multiply(1.5,0,1.5).add(RetreatDefense.movement(b).scale(.42));
        if (delta.lengthSqr()<.001) return;
        var point=b.position().add(delta);
        var floor=BlockPos.containing(point.x,point.y-.1,point.z);
        if (!b.level().hasChunkAt(floor)) return;
        for (int depth=0;depth<=6;depth++) {
            var pos=floor.below(depth);
            var state=b.level().getBlockState(pos);
            if (state.getFluidState().is(FluidTags.LAVA)) break;
            if (state.getFluidState().is(FluidTags.WATER) || !state.getCollisionShape(b.level(),pos).isEmpty()) return;
        }
        brake(b,floor);
    }

    public static void guard(NumenPlayer b) {
        if (b.isInWater() || b.isPassenger() || b.onClimbable()) return;
        if (!b.onGround()) {
            if (BodySchedule.of(b).combat() && (b.hurtTime > 0 || b.isBlocking()) && !b.isInLava() && !b.isFallFlying()) {
                var velocity = b.getDeltaMovement();
                var ahead = b.getBoundingBox().expandTowards(velocity.multiply(3,0,3)).move(0,-.4,0);
                if (lava(b,ahead)) {
                    var axis = velocity.multiply(-1,0,-1).normalize();
                    var k = b.controls();
                    k.stop();
                    k.set(Key.FORWARD,axis.dot(RetreatDefense.axis(b.getYRot()))>.38);
                    k.set(Key.BACK,axis.dot(RetreatDefense.axis(b.getYRot()))<-.38);
                    k.set(Key.RIGHT,axis.dot(RetreatDefense.axis(b.getYRot()+90))>.38);
                    k.set(Key.LEFT,axis.dot(RetreatDefense.axis(b.getYRot()+90))<-.38);
                }
            }
            return;
        }
        if (b.isInLava() || b.isFallFlying() || b.getAbilities().flying) return;
        if (b.controls().held(Key.JUMP)) {
            if (!safeJump(b)) {
                if (b.tickCount%10==0) com.strata.StrataMod.LOG.info("[strata-jump] denied owner={} pos={} velocity={}",
                        BodySchedule.of(b).owner(),b.blockPosition(),b.getDeltaMovement());
                brake(b, b.blockPosition());
            }
            return;
        }
        Vec3 dir = RetreatDefense.movement(b);
        Vec3 velocity = b.getDeltaMovement().multiply(1,0,1);
        if (dir.lengthSqr()==0 && velocity.lengthSqr()<.0025) return;
        Vec3 end = b.position().add(velocity.scale(2)).add(dir.scale(.65));
        int samples = Math.min(12, Math.max(1, (int)Math.ceil(b.position().distanceTo(end)*4)));
        for (int i=1; i<=samples; i++) {
            var point = b.position().lerp(end, (double)i/samples);
            var floor = BlockPos.containing(point.x,b.getY()-.1,point.z);
            AABB box = b.getBoundingBox().move(point.subtract(b.position()));
            if (!lava(b, box) && (BodySchedule.of(b).walking(b) || supported(b,floor))) continue;
            brake(b,floor);
            return;
        }
    }

    private static boolean safeJump(NumenPlayer b) {
        var path = DefensiveMotion.predict(b, 18, false, true);
        if (path == null) return false;
        for (int i = 1; i < path.length; i++) {
            var box = path[i];
            if (lava(b, box.minmax(path[i-1]))) return false;
            if (box.minY < b.getY() - 3 && !b.isInWater()) return false;
            if (box.minY > path[i-1].minY) continue;
            var feet = BlockPos.containing(DefensiveMotion.feet(box));
            if (b.level().getFluidState(feet).is(FluidTags.WATER)) return true;
            if (!b.level().noCollision(b, box.deflate(.035,0,.035).move(0,-.04,0))) return true;
        }
        return false;
    }

    public static boolean lava(NumenPlayer body, AABB box) {
        for (var pos : BlockPos.betweenClosed(BlockPos.containing(box.minX+.001,box.minY+.001,box.minZ+.001),
                BlockPos.containing(box.maxX-.001,box.maxY-.001,box.maxZ-.001))) {
            var fluid = body.level().getFluidState(pos);
            if (fluid.is(FluidTags.LAVA) && pos.getY()+fluid.getHeight(body.level(),pos)>box.minY) return true;
        }
        return false;
    }

    private static boolean safeBehind(NumenPlayer b, Vec3 from, Vec3 direction) {
        for (int i=1; i<=6; i++) {
            Vec3 offset = from.add(direction.scale(.4*i));
            var box = b.getBoundingBox().move(offset);
            if (!DefensiveMotion.loaded(b.level(),b.position(),b.position().add(offset))) return false;
            if (lava(b, box)) return false;
            if (!b.level().noCollision(b,box)) return true;
            if (b.level().noCollision(b,box.move(0,-.15,0))) return false;
        }
        return true;
    }

    static Vec3 sidestepping(NumenPlayer b, Vec3 incoming, boolean knockback) {
        Vec3 away = incoming.multiply(-1,0,-1).normalize();
        if (away.lengthSqr()<.9 || knockback && safeBehind(b,Vec3.ZERO,away)) return null;
        Vec3 side = new Vec3(-away.z,0,away.x);
        Vec3 best = null;
        double bestScore = -Double.MAX_VALUE;
        for (int sign : new int[]{1,-1}) {
            var delta = side.scale(sign);
            var box = b.getBoundingBox().expandTowards(delta);
            if (!DefensiveMotion.loaded(b.level(),b.position(),b.position().add(delta))
                    || !b.level().noCollision(b,box) || lava(b,box)
                    || b.level().noCollision(b,b.getBoundingBox().move(delta).move(0,-.12,0))) continue;
            if (knockback && !safeBehind(b,delta,away)) continue;
            var eye = b.getEyePosition().add(delta);
            double score = delta.dot(b.getDeltaMovement());
            if (!StrikePoint.clear(b,eye,eye.add(incoming.normalize().scale(5)))) score += 2;
            if (score > bestScore) { bestScore = score; best = delta; }
        }
        return best;
    }

    public static void protectBack(NumenPlayer b, net.minecraft.world.entity.LivingEntity threat) {
        if (!b.onGround() || b.isInWater() || b.isInLava() || b.mouse().digging()
                || b.distanceToSqr(threat)>20 || !b.isBlocking()) return;
        Vec3 step = sidestepping(b,threat.position().subtract(b.position()),true);
        if (step == null) return;
        var keys = b.controls();
        keys.stop();
        keys.release(Key.JUMP);
        keys.release(Key.SPRINT);
        keys.press(step.dot(RetreatDefense.axis(b.getYRot()+90))>0 ? Key.RIGHT : Key.LEFT);
    }

    private static boolean supported(NumenPlayer b, BlockPos floor) {
        for(int depth=0;depth<=3;depth++) {
            var pos = floor.below(depth);
            var state = b.level().getBlockState(pos);
            if (state.getFluidState().is(FluidTags.LAVA)) break;
            if (!state.getCollisionShape(b.level(),pos).isEmpty() || state.getFluidState().is(FluidTags.WATER)) return true;
        }
        return false;
    }

    private static void brake(NumenPlayer b, BlockPos floor) {
        var keys=b.controls();
        keys.stop();
        keys.release(Key.JUMP);
        keys.release(Key.SPRINT);
        keys.press(Key.SNEAK);
        if (b.tickCount%20==0) com.strata.StrataMod.LOG.info("[strata-edge] brake at={} ahead={}",b.blockPosition(),floor);
    }
}
