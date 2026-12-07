package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.StrataMod;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Tracks whether an automatic defense target can still make contact. */
public final class AutomaticThreats {
    private static final long OBSTRUCTED_TICKS = 40;
    private static final long FORGET_TICKS = 200;
    private static final double APPROACH_PROGRESS = 0.75;

    private final Map<UUID, Obstruction> obstructions = new HashMap<>();
    private ResourceKey<Level> dimension;
    private long sweepAt;

    private AutomaticThreats() {}

    public static boolean canEngage(NumenPlayer body, LivingEntity target) {
        if (target == null || !target.isAlive() || target.level() != body.level()) {
            return false;
        }
        AutomaticThreats state = body.state(AutomaticThreats.class, AutomaticThreats::new);
        return state.observe(body, target);
    }

    public static List<Mob> reachable(NumenPlayer body, List<Mob> threats) {
        return threats.stream().filter(threat -> canEngage(body, threat)).toList();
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
