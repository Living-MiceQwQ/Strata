package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.mixin.AbstractArrowAccess;
import com.strata.mixin.LargeFireballAccess;
import com.strata.mixin.ProjectileAccess;
import com.strata.mixin.ShulkerBulletAccess;
import com.strata.mixin.ThrownTridentAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.projectile.LlamaSpit;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.ShulkerBullet;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.entity.projectile.hurtingprojectile.AbstractHurtingProjectile;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.entity.projectile.hurtingprojectile.WitherSkull;
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.BreezeWindCharge;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static com.strata.tactics.DefensiveMotion.feet;
import static com.strata.tactics.DefensiveMotion.horizontal;

/** Looks ahead from the current server tick without changing entities, motion or equipment. */
final class ProjectileForecast {
    static final int HORIZON = 12;
    static final int SKELETON_DRAW_TICKS = 20;
    private static final double RANGE = 48;
    private static final int MELEE_HORIZON = 6;
    private static final double NO_OBSTRUCTION = Double.POSITIVE_INFINITY;

    enum Phase { DRAW, FLIGHT, MELEE }

    record Impact(Entity source, Phase phase, int ticks, Vec3 facing, DamageSource damage, float amount,
                  boolean piercing, boolean secondaryEffect) {}

    record Paths(List<Impact> moving, List<Impact> braking) {}

    record Segment(int ticks, Vec3 start, Vec3 end, double obstruction, double margin, double impactSpeed) {}

    private enum FlightType { ARROW, TRIDENT, SPIT, FIREBALL, WITHER_SKULL, WIND_CHARGE, SHULKER }

    private record Shot(Entity source, Phase phase, FlightType type, Vec3 origin, Vec3 velocity, int launch,
                        DamageSource damage, float strength, boolean critical, boolean piercing, boolean secondaryEffect,
                        double gravity, float waterDrag, Vec3 guidance) {}

    private final NumenPlayer body;
    private final ServerLevel level;

    ProjectileForecast(NumenPlayer body, ServerLevel level) {
        this.body = body;
        this.level = level;
    }

    Paths assess(boolean hasShield) {
        // Unshielded bodies also need time to step off an incoming flight path.
        AABB nearby = body.getBoundingBox().inflate(hasShield ? RANGE : 12);
        List<Shot> projectiles = level.getEntitiesOfClass(Projectile.class, nearby,
                        projectile -> !projectile.isRemoved())
                .stream().map(this::flying).filter(shot -> shot != null).toList();
        List<Mob> archers = hasShield
                ? com.strata.navigation.ThreatField.nearby(body).stream().filter(this::aimingAtBody).toList() : List.of();
        if (projectiles.isEmpty() && archers.isEmpty()) {
            return new Paths(List.of(), List.of());
        }

        AABB[] moving = DefensiveMotion.predict(body, HORIZON, false);
        AABB[] braking = hasShield ? DefensiveMotion.predict(body, HORIZON, true) : null;
        List<Impact> movingHits = new ArrayList<>();
        List<Impact> brakingHits = new ArrayList<>();
        for (Shot shot : projectiles) {
            List<Segment> path = trace(shot);
            recordHit(shot, path, moving, movingHits);
            if (braking != null) {
                recordHit(shot, path, braking, brakingHits);
            }
        }
        if (braking != null) {
            for (Mob archer : archers) {
                recordDraw(archer, moving, movingHits);
                recordDraw(archer, braking, brakingHits);
            }
            if (!movingHits.isEmpty()) {
                includeMelee(moving, braking, movingHits, brakingHits);
            }
        }
        return new Paths(movingHits, brakingHits);
    }

    private boolean aimingAtBody(Mob archer) {
        return archer.isAlive() && AutomaticThreats.targetOf(archer)==body
                && (archer.isUsingItem() && archer.getUseItem().is(Items.BOW) || archer.isHolding(Items.CROSSBOW))
                && archer.hasLineOfSight(body);
    }

    private void recordDraw(Mob archer, AABB[] movement, List<Impact> impacts) {
        boolean crossbow=archer.isHolding(Items.CROSSBOW);
        var weapon=crossbow ? (archer.getMainHandItem().is(Items.CROSSBOW) ? archer.getMainHandItem()
                : archer.getOffhandItem()) : archer.getUseItem();
        int draw = crossbow ? CrossbowTiming.draw(archer,weapon)
                : Math.max(0, SKELETON_DRAW_TICKS - archer.getTicksUsingItem());
        if (draw >= HORIZON) {
            return;
        }
        Vec3 origin = archer.getEyePosition().add(horizontal(archer.getDeltaMovement()).scale(draw));
        Vec3 feet = feet(movement[draw]);
        Vec3 eye = feet.add(0, body.getEyeHeight(), 0);
        if (!DefensiveMotion.loaded(level, origin, eye) || clip(archer, origin, eye).getType() != HitResult.Type.MISS) {
            return;
        }
        origin = origin.add(0, -0.1F, 0);
        Vec3 target = feet.add(0, movement[draw].getYsize() / 3, 0);
        Vec3 aim = target.subtract(origin);
        Vec3 velocity = aim.add(0, aim.horizontalDistance() * 0.2F, 0).normalize().scale(1.6F);
        DamageSource damage = body.damageSources().arrow(null, archer);
        float strength = 2.0F + level.getDifficulty().getId() * 0.25F;
        strength = EnchantmentHelper.modifyDamage(level, weapon, body, damage, strength);
        boolean piercing = crossbow && weapon.getEnchantments().keySet().stream()
                .anyMatch(key -> key.is(net.minecraft.world.item.enchantment.Enchantments.PIERCING));
        boolean effect = archer.getType() == EntityType.BOGGED || archer.getType() == EntityType.STRAY
                || archer.getType() == EntityType.PARCHED;
        Shot shot = new Shot(archer, Phase.DRAW, FlightType.ARROW, origin, velocity, draw, damage, strength,
                false, piercing, effect, 0.05, 0.6F, null);
        recordHit(shot, trace(shot), movement, impacts);
    }

    private Shot flying(Projectile projectile) {
        ProjectileAccess access = (ProjectileAccess) projectile;
        Entity owner = projectile.getOwner();
        if (!access.strata$canHitEntity(body) || (owner == body && ProjectileReturn.supports(projectile))) {
            return null;
        }
        FlightType type;
        DamageSource damage;
        float strength;
        float waterDrag = 0;
        boolean critical = false;
        boolean piercing = false;
        boolean effect = projectile.isOnFire();
        Vec3 guidance = null;
        Entity attacker = owner == null ? projectile : owner;
        if (projectile instanceof AbstractArrow arrow) {
            AbstractArrowAccess arrowAccess = (AbstractArrowAccess) arrow;
            if (arrow.isNoPhysics() || arrowAccess.strata$isInGround() || arrow.getDeltaMovement().lengthSqr() < 1.0E-6) {
                return null;
            }
            if (arrow instanceof ThrownTrident trident) {
                if (((ThrownTridentAccess) trident).strata$dealtDamage()) {
                    return null;
                }
                type = FlightType.TRIDENT;
                damage = body.damageSources().trident(trident, attacker);
                strength = 8;
            } else {
                type = FlightType.ARROW;
                damage = body.damageSources().arrow(arrow, attacker);
                strength = (float) arrowAccess.strata$baseDamage();
                critical = arrow.isCritArrow();
                PotionContents potion = arrow.getPickupItemStackOrigin().get(DataComponents.POTION_CONTENTS);
                if (potion != null) {
                    for (var applied : potion.getAllEffects()) {
                        effect |= applied.getEffect().value().getCategory() == MobEffectCategory.HARMFUL;
                    }
                }
            }
            if (arrow.getWeaponItem() != null) {
                strength = EnchantmentHelper.modifyDamage(level, arrow.getWeaponItem(), body, damage, strength);
            }
            piercing = arrow.getPierceLevel() > 0;
            waterDrag = arrowAccess.strata$waterInertia();
        } else if (projectile instanceof LlamaSpit spit && owner instanceof LivingEntity llama) {
            type = FlightType.SPIT;
            damage = body.damageSources().spit(spit, llama);
            strength = 1;
        } else if (projectile instanceof SmallFireball fireball) {
            type = FlightType.FIREBALL;
            damage = body.damageSources().fireball(fireball, owner);
            strength = 5;
            effect = true;
        } else if (projectile instanceof LargeFireball fireball) {
            type = FlightType.FIREBALL;
            damage = body.damageSources().fireball(fireball, owner);
            strength = 6;
            effect = true;
        } else if (projectile instanceof WitherSkull skull) {
            type = FlightType.WITHER_SKULL;
            damage = owner instanceof LivingEntity living
                    ? body.damageSources().witherSkull(skull, living) : body.damageSources().magic();
            strength = owner instanceof LivingEntity ? 8 : 5;
            effect = true;
        } else if (projectile instanceof BreezeWindCharge charge) {
            type = FlightType.WIND_CHARGE;
            damage = body.damageSources().windCharge(charge, owner instanceof LivingEntity living ? living : null);
            strength = 1;
            effect = true;
        } else if (projectile instanceof ShulkerBullet bullet) {
            type = FlightType.SHULKER;
            damage = body.damageSources().mobProjectile(bullet, owner instanceof LivingEntity living ? living : null);
            strength = 4;
            effect = true;
            ShulkerBulletAccess homing = (ShulkerBulletAccess) bullet;
            Entity target = EntityReference.getEntity(homing.strata$finalTarget(), level);
            if (target != null && target.isAlive() && !target.isSpectator()) {
                guidance = new Vec3(homing.strata$targetDeltaX(), homing.strata$targetDeltaY(), homing.strata$targetDeltaZ());
            }
        } else {
            // Splash potions and dragon breath apply effects independently of shield damage blocking.
            return null;
        }
        if (body.isInvulnerableTo(level, damage)) {
            return null;
        }
        return new Shot(projectile, Phase.FLIGHT, type, projectile.position(), projectile.getDeltaMovement(), 0,
                damage, strength, critical, piercing, effect, projectile.getGravity(), waterDrag, guidance);
    }

    private List<Segment> trace(Shot shot) {
        List<Segment> segments = new ArrayList<>();
        Vec3 start = shot.origin();
        Vec3 velocity = shot.velocity();
        Vec3 guidance = shot.guidance();
        for (int tick = shot.launch() + 1; tick <= HORIZON; tick++) {
            boolean water = tick == 1 && shot.source() instanceof Projectile projectile
                    ? projectile.isInWater() : belowWaterSurface(start);
            if (shot.source() instanceof AbstractHurtingProjectile missile) {
                float inertia = 0.95F;
                if (missile instanceof BreezeWindCharge) {
                    inertia = 1.0F;
                } else if (water) {
                    inertia = 0.8F;
                } else if (missile instanceof WitherSkull skull && skull.isDangerous()) {
                    inertia = 0.73F;
                }
                velocity = velocity.add(velocity.normalize().scale(missile.accelerationPower)).scale(inertia);
            } else if (shot.type() == FlightType.SHULKER) {
                if (guidance == null) {
                    velocity = velocity.add(0, -shot.gravity(), 0);
                } else {
                    guidance = new Vec3(Mth.clamp(guidance.x * 1.025, -1, 1), Mth.clamp(guidance.y * 1.025, -1, 1),
                            Mth.clamp(guidance.z * 1.025, -1, 1));
                    velocity = velocity.lerp(guidance, 0.2);
                }
            }
            Vec3 end = start.add(velocity);
            if (!DefensiveMotion.loaded(level, start, end)) {
                break;
            }
            HitResult wall = clip(shot.source(), start, end);
            Vec3 limit = wall.getLocation();
            double obstruction = wall.getType() == HitResult.Type.MISS ? NO_OBSTRUCTION : fraction(start, end, limit);
            int age = shot.phase() == Phase.DRAW ? tick - shot.launch() - 1 : shot.source().tickCount + tick - 1;
            float margin = Mth.clamp((age - 2) / 20.0F, 0.0F, 0.3F);
            if (!shot.piercing()) {
                EntityHitResult interceptor = ProjectileUtil.getEntityHitResult(level, shot.source(), start, limit,
                        new AABB(start, limit).inflate(1), target -> target != body && canIntercept(shot, target), margin);
                if (interceptor != null) {
                    obstruction = Math.min(obstruction, fraction(start, end, interceptor.getLocation()));
                }
            }
            double speed = velocity.length();
            if (water && usesArrowMotion(shot)) {
                speed *= shot.waterDrag();
            }
            segments.add(new Segment(tick, start, end, obstruction, margin, speed));
            if (obstruction < NO_OBSTRUCTION || (water && shot.type() == FlightType.SPIT)) {
                break;
            }
            if (usesArrowMotion(shot) || shot.type() == FlightType.SPIT) {
                velocity = velocity.scale(water ? shot.waterDrag() : 0.99F).add(0, -shot.gravity(), 0);
            }
            start = end;
        }
        return segments;
    }

    private boolean belowWaterSurface(Vec3 point) {
        BlockPos pos = BlockPos.containing(point);
        var fluid = level.getFluidState(pos);
        return fluid.is(FluidTags.WATER) && point.y < pos.getY() + fluid.getHeight(level, pos);
    }

    private static boolean usesArrowMotion(Shot shot) {
        return shot.type() == FlightType.ARROW || shot.type() == FlightType.TRIDENT;
    }

    private static boolean canIntercept(Shot shot, Entity target) {
        return shot.source() instanceof Projectile projectile
                ? ((ProjectileAccess) projectile).strata$canHitEntity(target)
                : target.canBeHitByProjectile() && !shot.source().isPassengerOfSameVehicle(target);
    }

    private HitResult clip(Entity context, Vec3 from, Vec3 to) {
        return level.clipIncludingBorder(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, context));
    }

    private void recordHit(Shot shot, List<Segment> path, AABB[] movement, List<Impact> impacts) {
        for (Segment segment : path) {
            AABB before = movement[segment.ticks() - 1];
            AABB after = movement[segment.ticks()];
            double time = impactFraction(segment, before, after);
            if (!Double.isFinite(time)) {
                continue;
            }
            Vec3 drift = after.getCenter().subtract(before.getCenter()).scale(time);
            Vec3 hit = segment.start().lerp(segment.end(), time);
            AABB box = before.move(drift);
            if (usesArrowMotion(shot) && !box.contains(hit)
                    && clip(shot.source(), hit, box.getCenter()).getType() != HitResult.Type.MISS) {
                continue;
            }
            Vec3 source = switch (shot.type()) {
                case SPIT -> segment.start();
                case SHULKER -> segment.end();
                default -> hit;
            };
            Vec3 direction = horizontal(source.subtract(feet(box))).normalize();
            float damage = shot.type() == FlightType.ARROW ? Mth.ceil(segment.impactSpeed() * shot.strength()) : shot.strength();
            if (shot.critical()) {
                damage += (damage / 2 + 1) / 2;
            }
            impacts.add(new Impact(shot.source(), shot.phase(), segment.ticks(), direction, shot.damage(), damage,
                    shot.piercing(), shot.secondaryEffect()));
            return;
        }
        recordSplash(shot, path, movement, impacts);
    }

    private void recordSplash(Shot shot, List<Segment> path, AABB[] movement, List<Impact> impacts) {
        if (path.isEmpty() || !(shot.source() instanceof Projectile projectile) || !ProjectileReturn.supports(projectile)) {
            return;
        }
        Segment last = path.getLast();
        if (!Double.isFinite(last.obstruction())) {
            return;
        }
        double radius = projectile instanceof LargeFireball fireball
                ? 2.0 * ((LargeFireballAccess) fireball).strata$explosionPower() : 6.0;
        Vec3 blast = last.start().lerp(last.end(), Math.max(0, last.obstruction() - 1.0E-5));
        AABB before = movement[last.ticks() - 1];
        AABB after = movement[last.ticks()];
        AABB box = before.move(after.getCenter().subtract(before.getCenter()).scale(last.obstruction()));
        Vec3 feet = feet(box);
        if (blast.distanceToSqr(feet) >= radius * radius || radius <= 0) {
            return;
        }
        double exposure = blastExposure(blast, box);
        boolean fireball = projectile instanceof LargeFireball;
        // Vanilla fireball explosions still deal one point at zero exposure within their radius.
        if (exposure == 0 && (!fireball || body.getHealth() + body.getAbsorptionAmount() > 1)) {
            return;
        }
        double strength = (1 - blast.distanceTo(feet) / radius) * exposure;
        float damage = fireball ? (float) ((strength * strength + strength) * 3.5 * radius + 1) : 0;
        impacts.add(new Impact(projectile, shot.phase(), last.ticks(), horizontal(blast.subtract(feet)).normalize(),
                body.damageSources().explosion(projectile, projectile.getOwner()), damage, false, true));
    }

    private double blastExposure(Vec3 blast, AABB box) {
        int exposed = 0;
        double[] samples = {0.1, 0.5, 0.9};
        for (double x : samples) {
            for (double y : samples) {
                for (double z : samples) {
                    Vec3 point = new Vec3(Mth.lerp(x, box.minX, box.maxX), Mth.lerp(y, box.minY, box.maxY),
                            Mth.lerp(z, box.minZ, box.maxZ));
                    if (clip(body, point, blast).getType() == HitResult.Type.MISS) {
                        exposed++;
                    }
                }
            }
        }
        return exposed / 27.0;
    }

    static double impactFraction(Segment segment, AABB before, AABB after) {
        Vec3 relativeEnd = segment.end().subtract(after.getCenter().subtract(before.getCenter()));
        Vec3 hit = before.clip(segment.start(), relativeEnd).orElse(null);
        if (hit == null && segment.margin() > 0) {
            hit = before.inflate(segment.margin()).clip(segment.start(), relativeEnd).orElse(null);
        }
        if (hit == null) {
            return NO_OBSTRUCTION;
        }
        double fraction = fraction(segment.start(), relativeEnd, hit);
        return fraction < segment.obstruction() ? fraction : NO_OBSTRUCTION;
    }

    private static double fraction(Vec3 start, Vec3 end, Vec3 point) {
        double length = start.distanceTo(end);
        return length < 1.0E-8 ? 0 : start.distanceTo(point) / length;
    }

    private void includeMelee(AABB[] moving, AABB[] braking, List<Impact> movingHits, List<Impact> brakingHits) {
        for (Mob mob : level.getEntitiesOfClass(Mob.class, body.getBoundingBox().inflate(6),
                mob -> mob.getTarget() == body && !(mob instanceof Creeper) && !(mob instanceof RangedAttackMob)
                        && mob.isAlive() && mob.hasLineOfSight(body))) {
            recordMelee(mob, moving, movingHits);
            recordMelee(mob, braking, brakingHits);
        }
    }

    private void recordMelee(Mob mob, AABB[] path, List<Impact> impacts) {
        float damage = mob.getAttributes().hasAttribute(Attributes.ATTACK_DAMAGE)
                ? (float) mob.getAttributeValue(Attributes.ATTACK_DAMAGE) : 0;
        if (damage <= 0) {
            return;
        }
        AABB reach = mob.getBoundingBox().inflate(0.8, 0, 0.8);
        Vec3 velocity = horizontal(mob.getDeltaMovement());
        for (int tick = 1; tick <= MELEE_HORIZON; tick++) {
            Vec3 drift = velocity.scale(tick);
            if (reach.move(drift).intersects(path[tick])) {
                Vec3 direction = horizontal(mob.position().add(drift).subtract(feet(path[tick]))).normalize();
                impacts.add(new Impact(mob, Phase.MELEE, tick, direction, body.damageSources().mobAttack(mob), damage, false, false));
                return;
            }
        }
    }
}
