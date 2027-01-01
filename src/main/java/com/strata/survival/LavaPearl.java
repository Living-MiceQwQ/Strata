package com.strata.survival;

import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.EnderpearlItem;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

record LavaPearl(Vec3 facing, int ticks) {
    private static final double RANGE = 14;
    private static final double GRAVITY = 0.03;
    private static final double AIR_DRAG = 0.99F;
    private static final double SPREAD = 0.0172275;
    // A 60-block fall leaves about 44 ticks. A pearl must be released near the top.
    private static final int MAX_FLIGHT = 48;

    static LavaPearl aim(NumenPlayer body, LavaTerrain terrain, BlockPos surface) {
        if (teleportDamage(body) >= body.getHealth() + body.getAbsorptionAmount()) {
            return null;
        }
        Vec3 start = body.getEyePosition().add(0, -0.1, 0);
        Vec3 motion = body.getKnownMovement();
        Vec3 inherited = body.onGround() ? new Vec3(motion.x, 0, motion.z) : motion;
        var banks = terrain.banks(surface, RANGE, 3);
        for (Vec3 shore : banks.subList(0, Math.min(12, banks.size()))) {
            for (double arc : new double[]{0, 0.5, 1, -0.5, 1.5}) {
                Vec3 facing = shore.add(0, arc, 0).subtract(start).normalize();
                LavaPearl shot = assess(body, terrain, start, facing, inherited);
                if (shot != null) {
                    return shot;
                }
            }
        }
        return null;
    }

    static boolean returning(NumenPlayer body, int limit) {
        if (body.getEnderPearls().isEmpty() || teleportDamage(body)>=body.getHealth()+body.getAbsorptionAmount()) return false;
        var terrain=new LavaTerrain(body);
        for (var pearl : body.getEnderPearls()) {
            if (!pearl.isAlive() || pearl.level()!=body.level()) continue;
            int ticks=flight(body,terrain,pearl.position(),pearl.getDeltaMovement());
            if (ticks>0 && ticks<=limit) return true;
        }
        return false;
    }

    static LavaPearl rescue(NumenPlayer body, LavaTerrain terrain, java.util.List<Vec3> pads, int limit) {
        if (teleportDamage(body) >= body.getHealth()+body.getAbsorptionAmount()) return null;
        var start = body.getEyePosition().add(0,-.1,0);
        var v = body.getKnownMovement();
        for (var pad : pads) {
            Vec3 delta = pad.subtract(start);
            if (delta.length() > 80) continue;
            for (int n=1; n<=Math.min(limit,MAX_FLIGHT); n++) {
                double factor=.99*(1-Math.pow(.99,n))/.01;
                Vec3 launch = delta.add(0,2.97*(n-factor),0).scale(1/factor).subtract(v);
                if (Math.abs(launch.length()-EnderpearlItem.PROJECTILE_SHOOT_POWER)>.4) continue;
                var shot = assess(body,terrain,start,launch.normalize(),v);
                if (shot!=null && shot.ticks<=limit) return shot;
            }
        }
        return null;
    }

    private static LavaPearl assess(NumenPlayer body, LavaTerrain terrain, Vec3 start, Vec3 facing, Vec3 inherited) {
        Vec3 velocity = facing.scale(EnderpearlItem.PROJECTILE_SHOOT_POWER).add(inherited);
        int ticks = flight(body, terrain, start, velocity);
        if (ticks == 0) {
            return null;
        }
        // Check the launch spread at its corners as well as the intended trajectory.
        double offset = SPREAD * EnderpearlItem.PROJECTILE_SHOOT_POWER;
        for (int x : new int[]{-1, 1}) {
            for (int y : new int[]{-1, 1}) {
                for (int z : new int[]{-1, 1}) {
                    int other = flight(body, terrain, start, velocity.add(x * offset, y * offset, z * offset));
                    if (other == 0) {
                        return null;
                    }
                    ticks = Math.max(ticks, other);
                }
            }
        }
        return new LavaPearl(facing, ticks);
    }

    private static int flight(NumenPlayer body, LavaTerrain terrain, Vec3 start, Vec3 velocity) {
        var level = body.level();
        Vec3 from = start;
        for (int tick = 1; tick <= MAX_FLIGHT; tick++) {
            velocity = velocity.add(0, -GRAVITY, 0).scale(AIR_DRAG);
            Vec3 to = from.add(velocity);
            AABB segment = new AABB(from, to).inflate(0.25);
            for (BlockPos pos : LavaTerrain.cells(segment)) {
                if (!level.hasChunkAt(pos) || level.getFluidState(pos).is(FluidTags.WATER)
                        || level.getBlockState(pos).is(Blocks.NETHER_PORTAL)
                        || level.getBlockState(pos).is(Blocks.END_PORTAL)
                        || level.getBlockState(pos).is(Blocks.END_GATEWAY)) {
                    return 0;
                }
            }
            BlockHitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, body));
            if (ProjectileUtil.getEntityHitResult(body, from, hit.getLocation(), segment,
                    e -> !e.isSpectator() && e.canBeHitByProjectile(), from.distanceToSqr(hit.getLocation())) != null) {
                return 0;
            }
            if (hit.getType() == HitResult.Type.BLOCK) {
                // Vanilla teleports to the pearl's previous tick position, not its impact point.
                // Fast downward throws can hit from more than 1.5 blocks above the floor.
                // Verify the actual remaining drop and the hit column, including head clearance.
                double drop = Math.min(3,body.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.SAFE_FALL_DISTANCE));
                return terrain.safeLanding(from, drop, 0.07) ? tick : 0;
            }
            from = to;
        }
        return 0;
    }

    private static float teleportDamage(NumenPlayer body) {
        var source = body.damageSources().enderPearl();
        float damage = 5F;
        if (!source.is(DamageTypeTags.BYPASSES_ARMOR)) {
            damage = CombatRules.getDamageAfterAbsorb(body, damage, source, body.getArmorValue(),
                    (float) body.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS));
        }
        var resistance = body.getEffect(MobEffects.RESISTANCE);
        if (resistance != null && !source.is(DamageTypeTags.BYPASSES_RESISTANCE)) {
            damage *= Math.max(0, 1 - 0.2F * (resistance.getAmplifier() + 1));
        }
        if (!source.is(DamageTypeTags.BYPASSES_ENCHANTMENTS)) {
            damage = CombatRules.getDamageAfterMagicAbsorb(damage,
                    EnchantmentHelper.getDamageProtection(body.level(), body, source));
        }
        return damage;
    }
}
