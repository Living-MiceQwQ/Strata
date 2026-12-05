package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import java.util.Comparator;
import java.util.Optional;

/** Bounded threat selection for the same-body tactical slice. */
final class VexTargeting {

    static final double SCAN_RADIUS = 12.0;

    private VexTargeting() {}

    static Optional<LivingEntity> nearestThreat(NumenPlayer body) {
        LivingEntity lastAttacker = body.getLastHurtByMob();
        java.util.List<LivingEntity> threats = new java.util.ArrayList<>();
        threats.addAll(body.level().getEntitiesOfClass(Monster.class,
                        body.getBoundingBox().inflate(SCAN_RADIUS),
                        mob -> mob.isAlive()
                                && body.distanceTo(mob) <= SCAN_RADIUS
                                && (mob == lastAttacker || mob.getTarget() == body)));
        if (TacticalSettings.pvpEnabled()) {
            threats.addAll(body.level().getEntitiesOfClass(ServerPlayer.class,
                    body.getBoundingBox().inflate(SCAN_RADIUS),
                    player -> isPvpThreat(body, player, lastAttacker)));
        }
        return threats.stream()
                .min(Comparator.comparingDouble(body::distanceToSqr))
                .map(entity -> entity);
    }

    private static boolean isPvpThreat(NumenPlayer body, Player player, LivingEntity lastAttacker) {
        if (!player.isAlive() || player.isSpectator() || player == body || body.isOwnedByPlayer(player.getUUID())) {
            return false;
        }
        // PvP is a duel response, never an unsolicited attack on a nearby player.
        return player == lastAttacker || player.getLastHurtByMob() == body;
    }
}
