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

    private static final ThreadLocal<Selection> SELECTION = new ThreadLocal<>();

    private record Selection(NumenPlayer body, boolean proactive) {}

    private VexTargeting() {}

    static LivingEntity select(NumenPlayer body, VexSwordPvpAccess controller) {
        String name = body.getScoreboardName();
        EffectiveSettings settings = EffectiveSettings.of(name);
        Selection selection = new Selection(body, settings.autoTarget() && settings.targetMobs());
        SELECTION.set(selection);
        try {
            LivingEntity target = controller.strata$findTarget();
            if (canDefendAgainst(selection, target)) {
                return target;
            }
            // Look for mobs already targeting the companion even if proactive targeting is off.
            return controller.strata$findAutoTarget(settings, name);
        } finally {
            SELECTION.remove();
        }
    }

    public static boolean selectingForNumen() {
        return SELECTION.get() != null;
    }

    public static boolean permitsMob(Mob mob) {
        Selection selection = SELECTION.get();
        return selection == null || canDefendAgainst(selection, mob);
    }

    private static boolean canDefendAgainst(Selection selection, LivingEntity target) {
        NumenPlayer body = selection.body();
        return admits(body, target, false)
                && (target instanceof Mob mob ? selection.proactive() || mob.getTarget() == body
                        || body.getLastHurtByMob() == mob : target instanceof ServerPlayer)
                && Permission.judge(body, Action.attack(target)).allowed()
                && AutomaticThreats.canEngage(body, target);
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
