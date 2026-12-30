package com.strata.tactics;

import com.dwinovo.numen.api.entity.Controls.Key;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.api.task.reflex.Reflex;
import com.strata.StrataMod;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;

import java.util.List;

import static com.strata.tactics.ProjectileForecast.Impact;
import static com.strata.tactics.ProjectileForecast.Phase;
import static com.strata.tactics.ShieldGuard.BLOCK_ORDER_MARGIN;
import static com.strata.tactics.ShieldGuard.canBlockInTime;

/** Deflects reachable threats and weighs shielding against following the current movement. */
public final class ProjectileDefenseChain implements Task, Reflex {
    public static final String ID = "strata_projectile_defense";
    private static final int EARLY_MARGIN = 1;

    private InteractionHand raisedShield;
    private java.util.UUID strataProjectile;
    private Choice pending;
    private ProjectileReturn pendingReturn;
    private Phase blockingPhase;
    private boolean sneaking;
    private Vec3 dodge;
    private boolean dodging;
    private long retryAt = Long.MIN_VALUE;

    @Override
    public boolean canRun(NumenPlayer body) {
        pending = null;
        pendingReturn = null;
        dodge = null;
        if (body.reflexPaused(ID) || body.isSpectator() || body.isCreative() || body.isSleeping()
                || !(body.level() instanceof ServerLevel level)) {
            return false;
        }
        ShieldGuard shield = level.getGameTime() >= retryAt ? ShieldGuard.inHand(body) : null;
        var paths = new ProjectileForecast(body, level).assess(shield != null);
        pendingReturn = ProjectileReturn.choose(body, paths.moving());
        if (pendingReturn != null) {
            return true;
        }
        if (shield == null && TacticalSettings.shieldEnabled() && level.getGameTime() >= retryAt
                && !paths.moving().isEmpty() && com.strata.survival.GearReplacement.readyShield(body)) {
            shield = ShieldGuard.inHand(body);
            paths = new ProjectileForecast(body, level).assess(true);
        }
        if (shield == null && body.onGround() && !body.isInLava() && !body.isInWater()) {
            for (Impact impact : paths.moving()) {
                if (impact.phase() != Phase.FLIGHT || impact.ticks() > 9 || impact.ticks() < 2) continue;
                dodge = Footing.sidestepping(body, impact.facing(), false);
                if (dodge != null) return true;
            }
        }
        if (shield == null || paths.moving().isEmpty() || paths.braking().isEmpty()) {
            return false;
        }
        pending = choose(body, shield, paths);
        if (pending != null && raisedShield == null) {
            sneaking = body.controls().held(Key.SNEAK);
        }
        return pending != null;
    }

    static boolean severe(double loss, double health) {
        return health > 0 && loss * 3 >= health * 2;
    }

    private Choice choose(NumenPlayer body, ShieldGuard shield, ProjectileForecast.Paths paths) {
        Vec3 look = Vec3.directionFromRotation(0, body.getYHeadRot());
        // Another task may drop its shield on preemption. Count its progress only when leaving it in control.
        boolean holding = raisedShield == shield.hand() && shield.using(body);
        int windup = holding ? shield.remaining(body) : shield.delay();
        int existing = !holding && shield.using(body) ? shield.remaining(body) : Integer.MAX_VALUE;
        Risk bestRisk = risk(body, shield, paths.moving(), look, existing);
        double health = body.getHealth() + body.getAbsorptionAmount();
        double interruption = !holding && body.isUsingItem() && !shield.using(body) ? 0.5 : 0;

        Choice best = null;
        for (Impact impact : paths.braking()) {
            boolean urgent = impact.phase() == Phase.FLIGHT && paths.moving().stream()
                    .anyMatch(hit -> hit.source() == impact.source()
                            && severe(risk(body, shield, List.of(hit), look, Integer.MAX_VALUE).damage(), health));
            if (impact.phase() == Phase.MELEE || !canBlockInTime(impact.ticks(), windup)
                    || (!holding && impact.ticks() > windup + BLOCK_ORDER_MARGIN + (urgent ? 4 : EARLY_MARGIN))) {
                continue;
            }
            Vec3 facing = impact.facing().lengthSqr() > 0 ? impact.facing() : look;
            if (blocked(shield, impact, facing) <= 0) {
                continue;
            }
            Risk risk = risk(body, shield, paths.braking(), facing, windup).withCost(urgent ? 0 : interruption);
            if (risk.betterThan(bestRisk, health) || (best != null && risk.equals(bestRisk)
                    && impact.ticks() < best.impact().ticks())) {
                bestRisk = risk;
                best = new Choice(impact, facing);
            }
        }
        return best;
    }

    private static Risk risk(NumenPlayer body, ShieldGuard shield, List<Impact> impacts, Vec3 facing, int windup) {
        double damage = 0;
        double cost = 0;
        float armor = body.getArmorValue();
        float toughness = (float) body.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
        var resistance = body.getEffect(MobEffects.RESISTANCE);
        for (Impact impact : impacts) {
            float remaining = impact.amount();
            if (windup != Integer.MAX_VALUE && canBlockInTime(impact.ticks(), windup)) {
                remaining -= blocked(shield, impact, facing);
            }
            if (remaining <= 0) {
                continue;
            }
            if (impact.secondaryEffect()) {
                cost += 2;
            }
            if (!impact.damage().is(DamageTypeTags.BYPASSES_ARMOR)) {
                remaining = CombatRules.getDamageAfterAbsorb(body, remaining, impact.damage(), armor, toughness);
            }
            if (resistance != null && !impact.damage().is(DamageTypeTags.BYPASSES_RESISTANCE)) {
                remaining *= Math.max(0, 1 - 0.2F * (resistance.getAmplifier() + 1));
            }
            if (!impact.damage().is(DamageTypeTags.BYPASSES_ENCHANTMENTS)) {
                remaining = CombatRules.getDamageAfterMagicAbsorb(remaining,
                        net.minecraft.world.item.enchantment.EnchantmentHelper.getDamageProtection(
                                body.level(), body, impact.damage()));
            }
            damage += remaining;
        }
        return new Risk(damage, cost);
    }

    private static float blocked(ShieldGuard shield, Impact impact, Vec3 facing) {
        if (impact.piercing() || (impact.source() instanceof Projectile projectile && ProjectileReturn.supports(projectile))
                || shield.protection().bypassedBy().map(impact.damage()::is).orElse(false)) {
            return 0;
        }
        double angle = Math.acos(Math.clamp(facing.dot(impact.facing()), -1, 1));
        return shield.protection().resolveBlockedDamage(impact.damage(), impact.amount(), angle);
    }

    @Override
    public TaskState tick(NumenPlayer body) {
        if (dodge != null) {
            body.controls().stop();
            body.look().faceToward(body.getX()+dodge.x,body.getZ()+dodge.z);
            body.controls().press(Key.FORWARD);
            dodging = true;
            return TaskState.RUNNING;
        }
        if (pendingReturn != null) {
            if (pendingReturn.attack(body)) {
                StrataMod.LOG.info("[strata-projectile] DEFLECT body={} source={} impact={}t",
                        body.getScoreboardName(), BuiltInRegistries.ENTITY_TYPE.getKey(pendingReturn.projectile().getType()),
                        pendingReturn.ticks());
            }
            return TaskState.RUNNING;
        }
        ShieldGuard shield = ShieldGuard.inHand(body);
        if (shield == null || pending == null || !canBlockInTime(pending.impact().ticks(), shield.remaining(body))) {
            return TaskState.RUNNING;
        }
        body.controls().stop();
        body.controls().set(Key.SNEAK, sneaking);
        Vec3 facing = pending.facing();
        body.look().faceToward(body.getX() + facing.x, body.getZ() + facing.z);
        if (!shield.raise(body)) {
            retryAt = body.level().getGameTime() + 2;
            return TaskState.RUNNING;
        }
        raisedShield = shield.hand();
        Impact impact = pending.impact();
        if (blockingPhase != impact.phase() || !impact.source().getUUID().equals(strataProjectile)) {
            strataProjectile = impact.source().getUUID();
            blockingPhase = impact.phase();
            StrataMod.LOG.info("[strata-projectile] BLOCK body={} source={} phase={} impact={}t uuid={} tick={} projectile={} readyIn={} yaw={} pitch={}",
                    body.getScoreboardName(), BuiltInRegistries.ENTITY_TYPE.getKey(impact.source().getType()),
                    blockingPhase, impact.ticks(), body.getUUID(), body.level().getGameTime(),
                    strataProjectile, shield.remaining(body), body.getYRot(), body.getXRot());
        }
        return TaskState.RUNNING;
    }

    @Override
    public void stop(NumenPlayer body, StopReason why) {
        if (dodging) body.controls().release(Key.FORWARD);
        dodging = false;
        ShieldGuard.release(body, raisedShield);
        if (blockingPhase != null) {
            StrataMod.LOG.info("[strata-projectile] released body={} reason={}", body.getScoreboardName(), why);
        }
        raisedShield = null;
        pending = null;
        pendingReturn = null;
        blockingPhase = null;
    }

    @Override
    public String name() {
        return ID;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String describe() {
        return "预判骷髅拉弓及飞来的弹射物，迎击可反弹的威胁，或在来得及时举盾。";
    }

    record Risk(double damage, double cost) {
        Risk withCost(double extra) {
            return new Risk(damage, cost + extra);
        }

        boolean betterThan(Risk other, double health) {
            if ((damage >= health) != (other.damage >= health)) {
                return damage < health;
            }
            return damage + cost < other.damage + other.cost;
        }
    }

    private record Choice(Impact impact, Vec3 facing) {}
}
