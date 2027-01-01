package com.strata.navigation;

import com.dwinovo.numen.api.entity.Controls;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.pathing.world.Kinematics;
import com.strata.survival.AirRescue;
import com.strata.survival.AirRescue.Danger;
import com.strata.survival.AirRescue.Impact;
import com.strata.tactics.VexDriver;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Extends the stock MLG reflex with a forecast and a keyboard-only approach to existing water. */
public final class FallRescue {
    private static final int MAX_TICKS = 48;
    private static final double VERTICAL_DRAG = 0.98;
    private static final double EPSILON = 1.0E-5;
    private static final double AIR_DRAG = Kinematics.AIR_DRAG;

    private long evaluatedAt = Long.MIN_VALUE;
    private long mlgWaterGraceUntil = Long.MIN_VALUE;
    private Aim alignment;
    private BlockPos approach;
    private boolean intervening;
    private boolean steering;

    public static FallRescue of(NumenPlayer body) {
        return body.state(FallRescue.class, FallRescue::new);
    }

    public void markWaterReclaiming(NumenPlayer body) {
        mlgWaterGraceUntil = body.level().getGameTime() + 10L;
    }

    public void clearWaterReclaiming() {
        mlgWaterGraceUntil = Long.MIN_VALUE;
    }

    public static boolean reclaimingWater(NumenPlayer body) {
        return of(body).mlgWaterGraceUntil >= body.level().getGameTime();
    }

    private long combatAt=Long.MIN_VALUE, riskSince=Long.MIN_VALUE;
    private boolean emergency, delegated;
    private long scanWaterAt;
    private Danger risk;

    public void combat(NumenPlayer b) { combatAt=b.level().getGameTime(); }
    public boolean overriding() { return emergency && intervening; }

    public boolean needsClutch(NumenPlayer body, boolean bucket, boolean soft) {
        long now=body.level().getGameTime();
        if (now==evaluatedAt) return intervening;
        evaluatedAt=now;
        intervening=false;
        delegated=false;
        var rescue=AirRescue.of(body);
        if (body.onGround() || body.isInWater() || body.isInLava() || body.isSwimming() || body.onClimbable()
                || body.isPassenger() || body.getAbilities().flying || body.isSpectator() || !body.isAlive()
                || body.reflexPaused("mlg")) {
            risk=null;
            return false;
        }
        boolean fighting=combatAt==now || emergency;
        var control=FlightControl.of(body);
        boolean landing=control.needsLanding(body) && !fighting;
        var v=body.getDeltaMovement();
        if (!rescue.active() && !body.isFallFlying() && v.y>-.12 && body.getY()>=body.level().getMinY()) {
            risk=null;
            return false;
        }
        Forecast forecast=new Forecast(body);
        var hit=forecast.impact();
        if (hit.danger()!=risk) { risk=hit.danger(); riskSince=now; }
        if (!rescue.active() && control.cruising(body) && risk!=Danger.VOID && risk!=Danger.WALL
                && !(risk==Danger.LAVA && hit.ticks()<5)) return false;
        if (!rescue.active() && AirRescue.pearlWillSave(body,hit)) return false;
        if (!rescue.active() && fighting && !emergency) {
            boolean lethal=lethal(body,hit);
            if (!lethal) return false;
            // Airborne is normal during Vex combos. Wait for evidence, but preserve the last usable ticks.
            int deadline=risk==Danger.VOID ? 14 : 5;
            boolean trying=VexDriver.recovering(body) || body.isFallFlying()
                    || body.getMainHandItem().is(Items.WATER_BUCKET) && risk==Danger.FLOOR;
            if (hit.ticks()>deadline || hit.ticks()>3 && now-riskSince < (trying ? 4 : 1)
                    || risk==Danger.VOID && body.isFallFlying() && v.y>=-.12 && hit.ticks()>3) return false;
        }
        if (!rescue.active() && !emergency && !landing) {
            if (risk==Danger.WATER || risk==Danger.FLOOR && hit.damage()<=0) return false;
            if (risk==Danger.LAVA && body.hasEffect(MobEffects.FIRE_RESISTANCE)) return false;
            var trip=com.dwinovo.numen.nav.Trip.current(body);
            if (trip!=null && trip.plannedFall() && risk==Danger.FLOOR && !lethal(body,hit)) return false;
            if (body.isFallFlying() && risk!=Danger.VOID && risk!=Danger.LAVA && risk!=Danger.WALL
                    && !(risk==Danger.FLOOR && hit.ticks()<7 && v.y<-.8)) return false;
            if (risk==Danger.UNKNOWN && v.y>-.7) return false;
        }
        boolean water=bucket && !body.level().environmentAttributes().getValue(
                net.minecraft.world.attribute.EnvironmentAttributes.WATER_EVAPORATES, BlockPos.containing(hit.feet()));
        boolean cushion=risk==Danger.FLOOR && (soft || water);
        alignment=null;
        if (!rescue.active() && !body.isFallFlying()) {
            alignment=approach==null ? null : forecast.toward(approach);
            if (alignment==null && now>=scanWaterAt) {
                alignment=forecast.reachableWater();
                scanWaterAt=now+3;
            }
            approach=alignment==null ? null : alignment.water();
            if (alignment!=null) {
                emergency=fighting;
                return intervening=true;
            }
        }
        if (!rescue.active() && cushion && water && hit.ticks()>=2
                && body.getDeltaMovement().horizontalDistance()<.35 && !body.isFallFlying()) {
            emergency=fighting;
            return intervening=true;
        }
        delegated=rescue.plan(body,hit,fighting,cushion);
        intervening=delegated || cushion;
        if (intervening && fighting) emergency=true;
        return intervening;
    }

    private static boolean lethal(NumenPlayer b,Impact hit) {
        if (hit.danger()==Danger.VOID) return true;
        if (b.getMainHandItem().is(Items.TOTEM_OF_UNDYING) || b.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) return false;
        float hp=b.getHealth()+b.getAbsorptionAmount();
        if (hit.danger()==Danger.LAVA)
            return !b.fireImmune() && !b.hasEffect(MobEffects.FIRE_RESISTANCE) && hp<=hit.damage();
        return (hit.danger()==Danger.FLOOR || hit.danger()==Danger.WALL) && hit.damage()>=hp;
    }

    public boolean steer(NumenPlayer body) {
        if (delegated) return AirRescue.of(body).execute(body);
        if (alignment == null) {
            if (steering) {
                body.controls().stop();
                steering = false;
            }
            return false;
        }
        steering = true;
        body.controls().releaseAll();
        Vec3 direction = alignment.direction();
        if (direction.lengthSqr() > 0) {
            body.look().faceToward(body.getX() + direction.x, body.getZ() + direction.z);
            body.controls().press(Controls.Key.FORWARD);
        }
        return true;
    }

    public void clear(NumenPlayer body) {
        if (AirRescue.of(body).active() || delegated) FlightControl.of(body).finish(body);
        AirRescue.of(body).reset();
        emergency=delegated=false;
        risk=null;
        evaluatedAt = Long.MIN_VALUE;
        alignment = null;
        approach = null;
        scanWaterAt=0;
        intervening = false;
        steering = false;
    }

    private record Aim(BlockPos water, Vec3 direction) {}
    private record Flight(AABB box, Vec3 velocity) {
        Vec3 feet() {
            return new Vec3((box.minX + box.maxX) / 2, box.minY, (box.minZ + box.maxZ) / 2);
        }
    }
    private record Step(Flight next, BlockPos water, boolean stopped) {}

    private static final class Forecast {
        private final NumenPlayer body;
        private final Level level;
        private final Flight start;
        private final double gravity;
        private final double reduction;
        private final double acceleration;
        private final Map<Long, ChunkAccess> chunks = new HashMap<>();

        Forecast(NumenPlayer body) {
            this.body = body;
            this.level = body.level();
            this.start = new Flight(body.getBoundingBox(), body.getDeltaMovement());
            this.gravity = body.isNoGravity() ? 0 : body.hasEffect(MobEffects.SLOW_FALLING)
                    ? Math.min(body.getGravity(), 0.01) : body.getGravity();
            double sneak = body.isCrouching() || body.isVisuallyCrawling()
                    ? body.getAttributeValue(Attributes.SNEAKING_SPEED) : 1;
            this.reduction = sneak * (body.isUsingItem() ? 0.2 : 1);
            this.acceleration = Kinematics.airAcceleration(false) * reduction;
        }

        Impact impact() {
            Flight flight=start;
            for (int tick=1;tick<=MAX_TICKS;tick++) {
                if (flight.feet().y<level.getMinY()) return new Impact(Danger.VOID,tick,flight.feet(),0);
                Step step=advance(flight,tick==1 ? heldInput() : Vec3.ZERO);
                if (step.next()==flight) break;
                var feet=step.next().feet();
                var swept=flight.box().expandTowards(feet.subtract(flight.feet())).deflate(.001);
                for (var cell: BlockPos.betweenClosed(BlockPos.containing(swept.minX,swept.minY,swept.minZ),
                        BlockPos.containing(swept.maxX,swept.maxY,swept.maxZ))) {
                    if (fluid(cell).is(FluidTags.LAVA))
                        return new Impact(Danger.LAVA,tick,feet,mitigate(4,body.damageSources().lava()));
                }
                if (body.isFallFlying()) {
                    var predicted=glide(flight.velocity());
                    double lost=predicted.horizontalDistance()-step.next().velocity().horizontalDistance();
                    if (lost>.3) return new Impact(Danger.WALL,tick,feet,
                            mitigate((float)(lost*10-3),body.damageSources().flyIntoWall()));
                }
                flight=step.next();
                if (step.water()!=null) return new Impact(Danger.WATER,tick,feet,0);
                if (step.stopped()) {
                    var floor=level.getBlockState(BlockPos.containing(feet.add(0,-.01,0)));
                    var boost=body.getEffect(MobEffects.JUMP_BOOST);
                    double fall=body.fallDistance+Math.max(0,start.feet().y-feet.y)
                            - body.getAttributeValue(Attributes.SAFE_FALL_DISTANCE)-(boost==null?0:1+boost.getAmplifier());
                    double factor=body.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER);
                    if (body.hasEffect(MobEffects.SLOW_FALLING) || floor.is(Blocks.SLIME_BLOCK) && !body.isShiftKeyDown()
                            || floor.is(Blocks.POWDER_SNOW)) factor=0;
                    if (floor.is(Blocks.HAY_BLOCK)) factor*=.2;
                    if (floor.is(net.minecraft.tags.BlockTags.BEDS)) factor*=.5;
                    return new Impact(Danger.FLOOR,tick,feet,mitigate((float)Math.ceil(Math.max(0,fall)*factor),body.damageSources().fall()));
                }
            }
            return new Impact(Danger.UNKNOWN,MAX_TICKS,flight.feet(),0);
        }

        private float mitigate(float damage, net.minecraft.world.damagesource.DamageSource source) {
            if (!source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_ARMOR))
                damage=net.minecraft.world.damagesource.CombatRules.getDamageAfterAbsorb(body,damage,source,
                        body.getArmorValue(),(float)body.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
            var buff=body.getEffect(MobEffects.RESISTANCE);
            if (buff!=null) damage*=Math.max(0,1-.2F*(buff.getAmplifier()+1));
            return net.minecraft.world.damagesource.CombatRules.getDamageAfterMagicAbsorb(damage,
                    net.minecraft.world.item.enchantment.EnchantmentHelper.getDamageProtection(body.level(),body,source));
        }

        private Vec3 heldInput() {
            Controls keys = body.controls();
            int forward = (keys.held(Controls.Key.FORWARD) ? 1 : 0) - (keys.held(Controls.Key.BACK) ? 1 : 0);
            int left = (keys.held(Controls.Key.LEFT) ? 1 : 0) - (keys.held(Controls.Key.RIGHT) ? 1 : 0);
            Vec3 input = new Vec3(left, 0, forward).scale(0.98 * reduction);
            if (input.lengthSqr() > 1) {
                input = input.normalize();
            }
            return input.yRot(-body.getYRot() * Mth.DEG_TO_RAD)
                    .scale(Kinematics.airAcceleration(body.isSprinting()) / 0.98);
        }

        Aim toward(BlockPos target) {
            FluidState water = fluid(target);
            if (!water.is(FluidTags.WATER)) {
                return null;
            }
            double surface = target.getY() + water.getHeight(level, target);
            Flight flight = start;
            Vec3 first = Vec3.ZERO;
            for (int tick = 0; tick < MAX_TICKS; tick++) {
                Vec3 feet = flight.feet();
                int remaining = Kinematics.ticksToLand(feet.y, flight.velocity().y, surface, gravity, MAX_TICKS - tick);
                // Minecraft clips downward motion before applying horizontal motion in each tick.
                // Have the center over the water one tick before reaching its surface.
                double influence = coastFactor(Math.max(1, remaining - 1));
                Vec3 velocity = flight.velocity();
                Vec3 error = new Vec3(target.getX() + 0.5 - feet.x - velocity.x * influence, 0,
                        target.getZ() + 0.5 - feet.z - velocity.z * influence);
                Vec3 direction = error.lengthSqr() > Mth.square(acceleration * influence / 2) ? error.normalize() : Vec3.ZERO;
                if (tick == 0) {
                    first = direction;
                }
                Step step = advance(flight, direction.scale(acceleration));
                if (step.stopped()) {
                    return target.equals(step.water()) ? new Aim(target, first) : null;
                }
                flight = step.next();
            }
            return null;
        }

        Aim reachableWater() {
            Vec3 center = start.feet();
            Vec3 drift = start.velocity();
            double reach = 0;
            double gainedSpeed = 0;
            int row = Mth.floor(center.y);
            BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
            for (int tick = 0; tick < MAX_TICKS && row >= level.getMinY(); tick++) {
                gainedSpeed += acceleration;
                reach += gainedSpeed;
                gainedSpeed *= AIR_DRAG;
                center = center.add(drift);
                drift = new Vec3(drift.x * AIR_DRAG, (drift.y - gravity) * VERTICAL_DRAG, drift.z * AIR_DRAG);
                while (row >= Math.max(level.getMinY(), Mth.floor(center.y))) {
                    // Only inspect water in columns the current momentum and air acceleration can reach
                    // at this height. Allow the body edge and the next tick's movement at a partial surface.
                    double radius = reach + start.box().getXsize() / 2 + gainedSpeed + drift.horizontalDistance();
                    List<BlockPos> possible = new ArrayList<>();
                    for (int x = Mth.floor(center.x - radius); x <= Mth.floor(center.x + radius); x++) {
                        for (int z = Mth.floor(center.z - radius); z <= Mth.floor(center.z + radius); z++) {
                            if (fluid(cell.set(x, row, z)).is(FluidTags.WATER)) {
                                possible.add(cell.immutable());
                            }
                        }
                    }
                    Vec3 projected = center;
                    possible.sort(Comparator.comparingDouble(pos -> Vec3.atCenterOf(pos).distanceToSqr(projected)));
                    for (BlockPos target : possible) {
                        Aim aim = toward(target);
                        if (aim != null) {
                            return aim;
                        }
                    }
                    row--;
                }
            }
            return null;
        }

        private Vec3 glide(Vec3 velocity) {
            return ((com.strata.mixin.GlidingAccess)(Object)body).strata$glideStep(velocity);
        }

        private Step advance(Flight flight, Vec3 input) {
            AABB box = flight.box();
            Vec3 motion = body.isFallFlying() ? glide(flight.velocity()) : flight.velocity().add(input);
            if (box.minY < level.getMinY() || !loaded(box.expandTowards(motion))) {
                return new Step(flight, null, true);
            }
            Vec3 delta = Entity.collideBoundingBox(body, motion, box, level, List.of());
            AABB moved = box.move(delta);
            boolean floor = delta.y > motion.y + EPSILON;
            // Same-tick impact only counts as safe if the engine's resetting ray reached water before impact.
            BlockPos water = floor ? waterBeforeImpact(flight.feet(), delta) : waterIn(moved);
            double vx = Math.abs(delta.x - motion.x) <= EPSILON ? motion.x * AIR_DRAG : 0;
            double vz = Math.abs(delta.z - motion.z) <= EPSILON ? motion.z * AIR_DRAG : 0;
            var after = body.isFallFlying() ? new Vec3(
                    Math.abs(delta.x-motion.x)<=EPSILON ? motion.x : 0, motion.y,
                    Math.abs(delta.z-motion.z)<=EPSILON ? motion.z : 0)
                    : new Vec3(vx, (motion.y - gravity) * VERTICAL_DRAG, vz);
            Flight next = new Flight(moved,after);
            return new Step(next, water, floor || water != null);
        }

        private BlockPos waterBeforeImpact(Vec3 feet, Vec3 movement) {
            double length = movement.length();
            if (length < 1) {
                return null;
            }
            Vec3 end = feet.add(movement.scale(Math.min(8, length) / length));
            BlockHitResult hit = level.clip(new ClipContext(feet, end, ClipContext.Block.FALLDAMAGE_RESETTING,
                    ClipContext.Fluid.WATER, body));
            return hit.getType() == HitResult.Type.BLOCK && fluid(hit.getBlockPos()).is(FluidTags.WATER)
                    ? hit.getBlockPos() : null;
        }

        private BlockPos waterIn(AABB moved) {
            AABB box = moved.deflate(0.001);
            BlockPos nearest = null;
            double distance = Double.POSITIVE_INFINITY;
            Vec3 center = box.getCenter();
            for (BlockPos cell : BlockPos.betweenClosed(Mth.floor(box.minX), Mth.floor(box.minY), Mth.floor(box.minZ),
                    Mth.floor(box.maxX), Mth.floor(box.maxY), Mth.floor(box.maxZ))) {
                FluidState state = fluid(cell);
                if (state.is(FluidTags.WATER) && cell.getY() + state.getHeight(level, cell) > box.minY) {
                    double offset = Vec3.atCenterOf(cell).distanceToSqr(center.x, box.minY, center.z);
                    if (offset < distance) {
                        distance = offset;
                        nearest = cell.immutable();
                    }
                }
            }
            return nearest;
        }

        private boolean loaded(AABB box) {
            for (int x = Mth.floor(box.minX) >> 4; x <= Mth.floor(box.maxX) >> 4; x++) {
                for (int z = Mth.floor(box.minZ) >> 4; z <= Mth.floor(box.maxZ) >> 4; z++) {
                    if (chunk(x, z) == null) {
                        return false;
                    }
                }
            }
            return true;
        }

        private FluidState fluid(BlockPos pos) {
            ChunkAccess chunk = chunk(pos.getX() >> 4, pos.getZ() >> 4);
            return chunk == null ? Fluids.EMPTY.defaultFluidState() : chunk.getFluidState(pos);
        }

        private ChunkAccess chunk(int x, int z) {
            long key = ChunkPos.asLong(x, z);
            if (!chunks.containsKey(key)) {
                chunks.put(key, body.level().getChunkSource().getChunkNow(x, z));
            }
            return chunks.get(key);
        }

        private static double coastFactor(int ticks) {
            return (1 - Math.pow(AIR_DRAG, ticks)) / (1 - AIR_DRAG);
        }
    }
}
