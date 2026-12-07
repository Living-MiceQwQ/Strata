package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.mixin.VexSwordPvpAccess;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.server.level.ServerPlayer;
import vexbot.EffectiveSettings;

/** The candidates a Numen body admits to Vex's original target selection. */
public final class VexTargeting {

    public static final double SCAN_RADIUS = 12.0;
    private static final ThreadLocal<NumenPlayer> BODY = new ThreadLocal<>();

    private VexTargeting() {}

    static LivingEntity select(NumenPlayer body, VexSwordPvpAccess controller) {
        BODY.set(body);
        try {
            LivingEntity target = controller.strata$findTarget();
            if (eligible(body, target)) {
                return target;
            }
            String name = body.getScoreboardName();
            return controller.strata$findAutoTarget(EffectiveSettings.of(name), name);
        } finally {
            BODY.remove();
        }
    }

    public static boolean selectingForNumen() {
        return BODY.get() != null;
    }

    public static boolean permitsMob(Mob mob) {
        NumenPlayer body = BODY.get();
        if (body == null) {
            return true;
        }
        EffectiveSettings settings = EffectiveSettings.of(body.getScoreboardName());
        return eligible(body, mob) && (mob.getTarget() == body || body.getLastHurtByMob() == mob
                || settings.autoTarget() && settings.targetMobs());
    }

    static boolean eligible(NumenPlayer body, LivingEntity target) {
        return admits(body, target, false) && body.distanceTo(target) <= SCAN_RADIUS;
    }

    public static boolean admits(NumenPlayer body, LivingEntity target, boolean ordered) {
        if (target == null || !target.isAlive() || target == body || target.level() != body.level()
                || target.isSpectator()) {
            return false;
        }
        if (target instanceof ServerPlayer player) {
            return TacticalSettings.pvpEnabled() && !body.isOwnedByPlayer(player.getUUID())
                    && (ordered || player == body.getLastHurtByMob() || player.getLastHurtByMob() == body);
        }
        return true;
    }
}
