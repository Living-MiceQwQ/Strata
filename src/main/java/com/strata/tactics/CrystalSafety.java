package com.strata.tactics;

/** An End crystal has power six. Entity damage can extend to twice that radius. */
public final class CrystalSafety {
    public static boolean safeStrike(com.dwinovo.numen.api.entity.NumenPlayer body,
                                     net.minecraft.world.entity.boss.enderdragon.EndCrystal target) {
        return target.isAlive() && !target.isInvulnerable() && body.onGround()
                && com.dwinovo.numen.api.entity.Reach.reaches(body.getEyePosition(), target.getBoundingBox(), body.entityInteractionRange())
                && coveredForMelee(net.minecraft.world.level.ServerExplosion.getSeenPercent(target.position(), body),
                        body.getHealth() + body.getAbsorptionAmount());
    }

    static final double BLAST_RADIUS = 12;

    private CrystalSafety() {}

    static boolean clearForShot(double distance, double speed, double flightTicks) {
        return distance > BLAST_RADIUS + speed * (Math.ceil(flightTicks) + 1);
    }

    static boolean coveredForMelee(double exposure, double health) {
        // Even at zero exposure vanilla adds one point of damage before difficulty scaling.
        return exposure == 0 && health > 2;
    }
}
