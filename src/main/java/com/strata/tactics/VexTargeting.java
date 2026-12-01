package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;

import java.util.Comparator;
import java.util.Optional;

/** Bounded threat selection for the first same-body melee slice. */
final class VexTargeting {

    static final double SCAN_RADIUS = 12.0;

    private VexTargeting() {}

    static Optional<LivingEntity> nearestThreat(NumenPlayer body) {
        LivingEntity lastAttacker = body.getLastHurtByMob();
        return body.level().getEntitiesOfClass(Monster.class,
                        body.getBoundingBox().inflate(SCAN_RADIUS),
                        mob -> mob.isAlive()
                                && body.distanceTo(mob) <= SCAN_RADIUS
                                && (mob == lastAttacker || mob.getTarget() == body))
                .stream()
                .min(Comparator.comparingDouble(body::distanceToSqr))
                .map(monster -> (LivingEntity) monster);
    }
}
