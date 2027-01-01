package com.strata.tactics;

import com.dwinovo.numen.api.combat.Aim;
import com.dwinovo.numen.api.combat.Flight;
import com.dwinovo.numen.api.combat.RangedWeapons;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.mixin.NumenBallisticsAccess;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;
import java.util.List;

/** One forecast per target part and search. No controller or inventory writes. */
public final class ArrowSolver {
    static final int[] BOW_DRAWS = {20,18,16,14,12,10};
    private static final int NUMEN_HORIZON = 80;
    private final Entity shooter, part;
    private final Forecast forecast;
    private final Vec3 origin;
    private final int limit;
    private boolean clearance;

    private ArrowSolver(Entity shooter, Entity target, Entity part, int limit) {
        this.shooter = shooter;
        this.part = part;
        this.limit = limit;
        origin = NumenBallisticsAccess.start(shooter);
        forecast = new Forecast(target, part);
    }

    record Plan(ArrowSolver solver, Flight.Arc flight, Aim aim, int draw) {
        boolean clear(Vec3 actual) {
            return solver.trace(actual, flight, (int)aim.travelTicks() + 1) != null;
        }
    }

    /** Numen supplies a fixed launch speed. Hitscan never enters this method. */
    public static Aim find(Level level, Entity shooter, Entity target, Flight.Arc flight, double range) {
        if (shooter.level() != level || target.level() != level || target.isRemoved()
                || !(flight.velocity() > 0 && flight.gravity() >= 0 && flight.drag() > 0)) return null;
        var solver = new ArrowSolver(shooter, target, target, NUMEN_HORIZON);
        if (solver.origin.distanceTo(target.getBoundingBox().getCenter()) > range) return null;
        Aim low = solver.solve(flight, false, false);
        return low != null ? low : solver.solve(flight, true, false);
    }

    private static Flight.Arc flight(Flight.Arc base, int draw) {
        double speed = draw == 0 ? base.velocity() : 3 * BowItem.getPowerForTime(draw);
        return new Flight.Arc(speed,base.gravity(),base.drag(),Math.min(.3,base.hitboxRadius()),
                base.copiesShooterVelocity());
    }

    enum Verdict { HIT, BLOCKED, MISS, UNSAFE, UNKNOWN }
    record Check(Verdict verdict, BlockHitResult wall, double miss) {}

    static Check checkBow(NumenPlayer body, Entity target, ItemStack stack, int draw) {
        var weapon = RangedWeapons.of(stack).orElse(null);
        if (draw <= 0 || weapon == null || !(weapon.flight(body,stack) instanceof Flight.Arc base))
            return new Check(Verdict.UNKNOWN,null,0);
        var solver = new ArrowSolver(body,target,target,ArrowArc.HORIZON);
        var hit = solver.trace(body.getViewVector(1),flight(base,draw),40);
        return hit == null ? new Check(solver.failure,solver.wall,0) : new Check(Verdict.HIT,null,hit.miss);
    }

    static Plan precision(NumenPlayer body, Entity target, ItemStack stack, int[] draws) {
        return precision(body,target,stack,draws,false);
    }

    static Plan precision(NumenPlayer body, Entity target, ItemStack stack, int[] draws, boolean clearance) {
        var weapon = RangedWeapons.of(stack).orElse(null);
        if (weapon == null || !(weapon.flight(body,stack) instanceof Flight.Arc base)) return null;
        Entity[] parts = target instanceof EnderDragon dragon ? dragon.getSubEntities() : new Entity[]{target};
        var solvers = new ArrowSolver[parts.length];
        for (boolean high : new boolean[]{false,true}) {
            for (int j=0; j<parts.length; j++) {
                if (!parts[j].isPickable()) continue;
                if (solvers[j] == null) solvers[j] = new ArrowSolver(body,target,parts[j],ArrowArc.HORIZON);
                solvers[j].clearance = clearance;
                for (int i=0; i<draws.length; i++) {
                    int draw = draws[high ? draws.length - 1 - i : i];
                    // VanillaRanged reports a 15-tick estimate. Use the actual draw at release.
                    var flight = flight(base,draw);
                    Aim aim = solvers[j].solve(flight,high,true);
                    if (aim != null) return new Plan(solvers[j],flight,aim,draw);
                }
            }
        }
        return null;
    }

    private Vec3 inherited(Flight.Arc flight) {
        return NumenBallisticsAccess.inherited(shooter.getKnownMovement(),shooter.onGround(),
                flight.copiesShooterVelocity());
    }

    private Aim solve(Flight.Arc flight, boolean high, boolean precise) {
        var box = part.getBoundingBox();
        var center = box.getCenter();
        Vec3 initial = inherited(flight);
        var root = ArrowArc.solve(tick -> {
            AABB predicted = forecast.at(tick);
            return predicted == null ? null : predicted.getCenter().subtract(origin);
        },initial,flight,high,limit);
        if (root == null) return null;
        double ticks = root.ticks();
        double travel = ArrowArc.factor(ticks,flight.drag());
        Entity target = forecast.target;
        if (precise) {
            double sigma = flight.velocity() * .0172275 / Math.sqrt(6) * travel;
            double drift = target.getDeltaMovement().horizontalDistance() * ticks * .1;
            if (Math.hypot(sigma,drift) > part.getBbWidth() * .5 + flight.hitboxRadius()
                    || high && !(target instanceof EndCrystal) && (!target.onGround() || drift > .25)) return null;
            if (target instanceof EndCrystal && !CrystalSafety.clearForShot(shooter.distanceTo(target),
                    shooter.getDeltaMovement().length(),ticks)) return null;
        }
        // Offset the solved launch velocity by the displacement to each sampled point.
        // The final simulation rejects samples outside the actual moving hitbox.
        Aim best = null;
        double score = Double.POSITIVE_INFINITY;
        Vec3 launch = root.direction().scale(flight.velocity());
        for (Vec3 point : NumenBallisticsAccess.samples(box)) {
            Vec3 offset = point.subtract(center);
            // A lob can span 128 segments. Limit the multi-draw search to center and face centers.
            if (precise && (Math.abs(offset.x) > 1e-6 ? 1 : 0) + (Math.abs(offset.y) > 1e-6 ? 1 : 0)
                    + (Math.abs(offset.z) > 1e-6 ? 1 : 0) > 1) continue;
            Vec3 direction = launch.add(offset.scale(1 / travel)).normalize();
            Hit hit = trace(direction,flight,(int)Math.ceil(ticks)+2);
            if (hit == null) continue;
            double cost = hit.miss + Aim.angleDegrees(shooter.getViewVector(1),direction)*.03 + hit.tick*.01;
            // Near a lip, prefer a line that still connects with a small vertical spread.
            boolean narrow = clearance && (trace(direction.add(0,.012,0).normalize(),flight,hit.tick+2) == null
                    || trace(direction.add(0,-.012,0).normalize(),flight,hit.tick+2) == null);
            if (narrow) cost += 2;
            if (cost < score) {
                score = cost;
                best = new Aim(shooter.getEyePosition().add(direction.scale(64)),direction,hit.tick);
                if (precise && !narrow && offset.lengthSqr() < 1e-12) break;
            }
        }
        return best;
    }

    private record Hit(int tick, double miss) {}

    private Verdict failure;
    private BlockHitResult wall;

    private Hit trace(Vec3 direction, Flight.Arc flight, int budget) {
        failure = Verdict.UNKNOWN;
        wall = null;
        Vec3 pos = origin;
        Vec3 v = direction.scale(flight.velocity()).add(inherited(flight));
        var level = shooter.level();
        for (int tick=1; tick<=Math.min(limit,budget); tick++) {
            Vec3 end = pos.add(v);
            AABB box = forecast.at(tick);
            if (box == null || !DefensiveMotion.loaded(level,pos,end)) return null;
            var inflated = box.inflate(flight.hitboxRadius());
            var hit = inflated.clip(pos,end);
            Vec3 stop = hit.orElse(end);
            var wall = level.clip(new ClipContext(pos,stop,ClipContext.Block.COLLIDER,ClipContext.Fluid.ANY,shooter));
            if (NumenBallisticsAccess.obstruction(shooter,part,pos,stop,flight.hitboxRadius())
                    < pos.distanceToSqr(wall.getType() == HitResult.Type.MISS ? stop : wall.getLocation())) {
                failure = Verdict.UNSAFE;
                return null;
            }
            if (wall.getType() != HitResult.Type.MISS) {
                if (level.getFluidState(wall.getBlockPos()).isEmpty()
                        && origin.distanceToSqr(wall.getLocation()) < origin.distanceToSqr(box.getCenter())) {
                    this.wall = wall;
                    failure = Verdict.BLOCKED;
                }
                return null;
            }
            if (hit.isPresent() || inflated.contains(pos))
                return new Hit(tick,NumenBallisticsAccess.miss(box.getCenter(),pos,end));
            pos = end;
            v = v.scale(flight.drag()).add(0,-flight.gravity(),0);
        }
        failure = Verdict.MISS;
        return null;
    }

    private static final class Forecast {
        private final Entity target;
        private final AABB[] boxes = new AABB[ArrowArc.HORIZON+1];
        private Vec3 velocity;
        private final Vec3 stride;
        private int last;
        Forecast(Entity target, Entity part) {
            this.target = target;
            boxes[0] = part.getBoundingBox();
            velocity = target.getDeltaMovement();
            Vec3 observed = target.position().subtract(target.xo,target.yo,target.zo);
            // Preserve sustained lateral motion but let the impulse from a hit decay.
            stride = observed.horizontalDistance() < .55 && observed.dot(velocity) > 0
                    ? new Vec3(observed.x,0,observed.z) : Vec3.ZERO;
            if (target instanceof EnderDragon) {
                Vec3 delta = part.position().subtract(part.xo,part.yo,part.zo);
                if (delta.lengthSqr() < 9) velocity = delta;
            }
        }
        AABB at(int tick) {
            if (target instanceof EndCrystal) return boxes[0];
            if (target instanceof EnderDragon) return boxes[0].move(velocity.scale(tick));
            while (last < tick) {
                var prev = boxes[last];
                var swept = prev.expandTowards(velocity);
                if (!DefensiveMotion.loaded(target.level(),new Vec3(swept.minX,swept.minY,swept.minZ),
                        new Vec3(swept.maxX,swept.maxY,swept.maxZ))) return null;
                Vec3 moved = Entity.collideBoundingBox(target,velocity,prev,target.level(),List.of());
                boxes[++last] = prev.move(moved);
                boolean water = target.level().getFluidState(net.minecraft.core.BlockPos.containing(
                        DefensiveMotion.feet(boxes[last]))).is(net.minecraft.tags.FluidTags.WATER);
                double gravity = target.isNoGravity() ? 0 : target.getGravity();
                boolean grounded = velocity.y < 0 && moved.y != velocity.y;
                double drag = water ? .8 : grounded ? .91 * target.level().getBlockState(
                        net.minecraft.core.BlockPos.containing(DefensiveMotion.feet(boxes[last]).add(0,-.5,0)))
                        .getBlock().getFriction() : .91;
                Vec3 momentum = moved.lerp(water ? Vec3.ZERO : stride, 1 - drag);
                velocity = new Vec3(moved.x == velocity.x ? momentum.x : 0,
                        ((moved.y == velocity.y ? moved.y : 0) - gravity)*(water ? .8 : .98),
                        moved.z == velocity.z ? momentum.z : 0);
            }
            return boxes[tick];
        }
    }
}
