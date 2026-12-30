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

    private static final ThreadLocal<LivingEntity> EXCLUDED = new ThreadLocal<>();

    static LivingEntity alternate(NumenPlayer body, VexSwordPvpAccess controller, LivingEntity shell) {
        String name = body.getScoreboardName();
        SELECTION.set(body);
        EXCLUDED.set(shell);
        try {
            var next = controller.strata$findAutoTarget(EffectiveSettings.of(name), name);
            return eligible(body, next) ? next : null;
        } finally {
            SELECTION.remove();
            EXCLUDED.remove();
        }
    }

    public static boolean choosingAlternate() { return EXCLUDED.get() != null; }

    public static boolean permitsPlayer(ServerPlayer player) {
        return !choosingAlternate() || eligible(SELECTION.get(), player);
    }

    static boolean eligible(NumenPlayer body, LivingEntity next) {
        if (next == null || next == EXCLUDED.get() || CombatTargets.of(next) != CombatTargets.NORMAL
                || !admits(body, next, true) || next.isRemoved()
                || body.distanceTo(next) > vexbot.bot.ai.RangedController.MAX_RANGE || !body.hasLineOfSight(next))
            return false;
        boolean threat = next instanceof Mob mob && AutomaticThreats.targetOf(mob) == body
                || next instanceof ServerPlayer && next == body.getLastHurtByMob() && body.tickCount - body.getLastHurtByMobTimestamp() <= 100;
        return (VexOrderTask.ordered(body, next) || threat) && Permission.judge(body, Action.attack(next)).allowed();
    }

    public static String denial(NumenPlayer body, LivingEntity target) {
        if (target == body) return "Cannot target yourself";
        if (target.isSpectator() || target instanceof ServerPlayer p && p.isCreative())
            return "Cannot attack a creative or spectator player";
        if (target instanceof ServerPlayer player) {
            String reason = PlayerCombat.denial(body.getUUID(), body.getOwnerUuid(), player);
            if (reason != null) return reason;
        }
        return "Target is dead, unavailable or in a different dimension";
    }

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
            LivingEntity fallback = controller.strata$findAutoTarget(settings, name);
            return canDefendAgainst(body, fallback) ? fallback : null;
        } finally {
            SELECTION.remove();
        }
    }

    public static boolean selectingForNumen() {
        return SELECTION.get() != null;
    }

    public static boolean permitsMob(Mob mob) {
        NumenPlayer body = SELECTION.get();
        return choosingAlternate() ? eligible(body, mob) : body == null || canDefendAgainst(body, mob);
    }

    private static boolean canDefendAgainst(NumenPlayer body, LivingEntity target) {
        return admits(body, target, false)
                && (target instanceof Mob || target instanceof ServerPlayer)
                && Permission.judge(body, Action.attack(target)).allowed()
                && AutomaticThreats.canDefendAgainst(body, target);
    }

    public static boolean admits(NumenPlayer body, LivingEntity target, boolean ordered) {
        if (!body.isAlive() || target == null || !target.isAlive() || target == body || target.level() != body.level()
                || target.isSpectator()) {
            return false;
        }
        if (target instanceof ServerPlayer player) {
            return PlayerCombat.denial(body.getUUID(), body.getOwnerUuid(), player) == null
                    && (ordered || player == body.getLastHurtByMob() || player.getLastHurtByMob() == body);
        }
        return true;
    }
}
