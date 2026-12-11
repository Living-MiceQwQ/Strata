package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.strata.mixin.VexSwordPvpAccess;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.server.level.ServerPlayer;
import vexbot.EffectiveSettings;

/** The candidates a Numen body admits to Vex's original target selection. */
public final class VexTargeting {

    private static final ThreadLocal<NumenPlayer> SELECTION = new ThreadLocal<>();

    private VexTargeting() {}

    static LivingEntity select(NumenPlayer body, VexSwordPvpAccess controller) {
        String name = body.getScoreboardName();
        EffectiveSettings settings = EffectiveSettings.of(name);
        SELECTION.set(body);
        try {
            LivingEntity target = controller.strata$findTarget();
            if (canDefendAgainst(body, target)) {
                return target;
            }
            return controller.strata$findAutoTarget(settings, name);
        } finally {
            SELECTION.remove();
        }
    }

    public static boolean selectingForNumen() {
        return SELECTION.get() != null;
    }

    public static boolean permitsMob(Mob mob) {
        NumenPlayer body = SELECTION.get();
        return body == null || canDefendAgainst(body, mob);
    }

    private static boolean canDefendAgainst(NumenPlayer body, LivingEntity target) {
        return admits(body, target, false)
                && (target instanceof Mob || target instanceof ServerPlayer)
                && Permission.judge(body, Action.attack(target)).allowed()
                && AutomaticThreats.canDefendAgainst(body, target);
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
