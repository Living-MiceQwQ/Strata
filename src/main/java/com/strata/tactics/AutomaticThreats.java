package com.strata.tactics;

import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;
import com.dwinovo.numen.combat.Menace;
import com.strata.StrataMod;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.CrossbowAttackMob;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.entity.monster.Guardian;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.entity.monster.breeze.Breeze;
import net.minecraft.world.entity.monster.illager.Evoker;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.monster.zombie.Drowned;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Tracks whether an automatic defense target can still make contact. */
public final class AutomaticThreats {
    private static final long OBSTRUCTED_TICKS = 40;
    private static final long FORGET_TICKS = 200;
    private static final double APPROACH_PROGRESS = 0.75;
    private static final double RANGED_DISTANCE = 10;
    private static final double MELEE_DISTANCE = 5;

    private final Map<UUID, Obstruction> obstructions = new HashMap<>();
    private ResourceKey<Level> dimension;
    private long sweepAt;
    private Level pursuitLevel;
    private long pursuitTick = Long.MIN_VALUE;
    private List<Mob> pursuers = List.of();
    private final Set<UUID> lockedEndermen = new HashSet<>();

    private AutomaticThreats() {}

    public static boolean canDefendAgainst(NumenPlayer body, LivingEntity target) {
        if (target instanceof Mob mob && (!isCandidate(body, mob) || forcesRetreat(body, mob)
                || (mob instanceof EnderMan && !withinMeleeThreat(body, mob)))) {
            return false;
        }
        return canEngage(body, target);
    }

    public static boolean isCandidate(NumenPlayer body, Mob mob) {
        if (!mob.isAlive() || mob.level() != body.level() || targetOf(mob) != body) {
            return false;
        }
        if (mob instanceof EnderMan) {
            return true;
        }
        double distance = hasRangedAttack(mob) ? RANGED_DISTANCE : MELEE_DISTANCE;
        return mob.distanceToSqr(body) <= distance * distance;
    }

    public static boolean withinMeleeThreat(NumenPlayer body, Mob mob) {
        return mob.distanceToSqr(body) <= MELEE_DISTANCE * MELEE_DISTANCE;
    }

    public static boolean forcesRetreat(NumenPlayer body, Mob mob) {
        return isCandidate(body, mob) && unansweredRangedThreat(body, mob);
    }

    public static boolean unansweredRangedThreat(NumenPlayer body, Mob mob) {
        return !withinMeleeThreat(body, mob) && hasRangedAttack(mob) && !hasRangedDefense(body);
    }

    static boolean hasRangedDefense(NumenPlayer body) {
        var inventory = body.getInventory();
        boolean bowsEnabled = VexRangedAttack.enabled(body);
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var item = inventory.getItem(slot);
            if (ShieldGuard.usable(body, item) || (bowsEnabled && VexRangedAttack.usable(body, item))) {
                return true;
            }
        }
        return ShieldGuard.usable(body, body.getOffhandItem());
    }

    public static List<Mob> pursuers(NumenPlayer body) {
        AutomaticThreats state = body.state(AutomaticThreats.class, AutomaticThreats::new);
        if (state.pursuitLevel != body.level() || state.pursuitTick != body.level().getGameTime()) {
            var found = new ArrayList<Mob>();
            for (Mob mob : Menace.hostilesAround(body, RANGED_DISTANCE)) {
                if (!(mob instanceof EnderMan) && isCandidate(body, mob) && canEngage(body, mob)) {
                    found.add(mob);
                }
            }
            var endermen = body.level().getEntities(EntityType.ENDERMAN, mob -> isCandidate(body, mob));
            state.noteEndermen(body, endermen);
            found.addAll(endermen);
            found.sort(Comparator.comparingDouble(body::distanceToSqr));
            state.pursuers = List.copyOf(found);
            state.pursuitLevel = body.level();
            state.pursuitTick = body.level().getGameTime();
        }
        return state.pursuers;
    }

    private void noteEndermen(NumenPlayer body, List<? extends Mob> endermen) {
        boolean distantLock = endermen.stream().anyMatch(mob -> !withinMeleeThreat(body, mob)
                && !lockedEndermen.contains(mob.getUUID()));
        lockedEndermen.clear();
        endermen.forEach(mob -> lockedEndermen.add(mob.getUUID()));
        if (distantLock) {
            NumenEvents.emit(body, EventTypes.REFLEX, Map.of("reflex", "flee"), "An Enderman is targeting me.", false);
        }
    }

    public static LivingEntity targetOf(Mob mob) {
        LivingEntity target = mob.getTarget();
        if (target != null) {
            return target;
        }
        var memory = mob.getBrain().getMemoryInternal(MemoryModuleType.ATTACK_TARGET);
        return memory == null ? null : memory.orElse(null);
    }

    public static boolean hasRangedAttack(Mob mob) {
        if (mob instanceof Drowned) {
            return mob.getMainHandItem().is(Items.TRIDENT);
        }
        if (mob instanceof AbstractSkeleton) {
            return mob.isHolding(Items.BOW);
        }
        if (mob instanceof CrossbowAttackMob) {
            return mob.isHolding(Items.CROSSBOW);
        }
        return mob instanceof RangedAttackMob || mob instanceof Blaze || mob instanceof Breeze
                || mob instanceof Evoker || mob instanceof Ghast || mob instanceof Guardian
                || mob instanceof Shulker || mob instanceof Warden;
    }

    public static boolean canEngage(NumenPlayer body, LivingEntity target) {
        if (target == null || !target.isAlive() || target.level() != body.level()) {
            return false;
        }
        AutomaticThreats state = body.state(AutomaticThreats.class, AutomaticThreats::new);
        return state.observe(body, target);
    }

    public static List<Mob> reachable(NumenPlayer body, List<Mob> threats) {
        return threats.stream().filter(threat -> canDefendAgainst(body, threat)).toList();
    }

    private boolean observe(NumenPlayer body, LivingEntity target) {
        long now = body.level().getGameTime();
        if (!body.level().dimension().equals(dimension)) {
            dimension = body.level().dimension();
            obstructions.clear();
            sweepAt = now + FORGET_TICKS;
        }
        if (now >= sweepAt) {
            obstructions.values().removeIf(entry -> now - entry.lastSeen > FORGET_TICKS);
            sweepAt = now + FORGET_TICKS;
        }

        UUID id = target.getUUID();
        if (body.hasLineOfSight(target)) {
            obstructions.remove(id);
            return true;
        }

        double distance = body.distanceTo(target);
        int hitTick = target == body.getLastHurtByMob() ? body.getLastHurtByMobTimestamp() : -1;
        Obstruction obstruction = obstructions.get(id);
        if (obstruction == null || now - obstruction.lastSeen > FORGET_TICKS) {
            obstruction = new Obstruction(now, distance, hitTick);
            obstructions.put(id, obstruction);
        }
        boolean wasBlocked = obstruction.blocked;
        boolean eligible = obstruction.observe(now, distance, hitTick);
        if (!eligible && !wasBlocked) {
            StrataMod.LOG.info("[strata-combat] dropping obstructed threat body={} target={}",
                    body.getScoreboardName(), target.getName().getString());
        }
        return eligible;
    }

    static final class Obstruction {
        private long lastSeen;
        private long lastProgress;
        private double closest;
        private int hitTick;
        private boolean blocked;

        Obstruction(long now, double distance, int hitTick) {
            lastSeen = now;
            lastProgress = now;
            closest = distance;
            this.hitTick = hitTick;
        }

        boolean observe(long now, double distance, int hitTick) {
            lastSeen = now;
            if (hitTick > this.hitTick || distance <= closest - APPROACH_PROGRESS) {
                lastProgress = now;
                closest = distance;
                this.hitTick = Math.max(this.hitTick, hitTick);
            }
            blocked = now - lastProgress >= OBSTRUCTED_TICKS;
            return !blocked;
        }
    }
}
