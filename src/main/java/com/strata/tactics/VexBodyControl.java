package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Permission;
import com.strata.agent.Abilities;
import com.strata.agent.AgentAccess;
import net.minecraft.core.BlockPos;
import com.dwinovo.numen.permission.Verdict;
import com.strata.body.BodyAction;
import com.strata.body.BodyPort;
import com.strata.body.MoveIntent;
import com.strata.mixin.VexActionAccess;
import com.strata.mixin.VexActionPackAccess;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.EnderDragonPart;
import net.minecraft.world.level.Level;
import vexbot.fakeplayer.bot.BotPlayerActionPack;

/** Translates Vex commands during the tick in which this Numen task owns the body. */
public final class VexBodyControl extends BotPlayerActionPack {

    private static final ThreadLocal<VexBodyControl> ACTIVE = new ThreadLocal<>();

    private final NumenPlayer body;
    private final BodyPort port;
    private LivingEntity target;
    private long lastOrderFight = Long.MIN_VALUE;

    public boolean inCombat() { return target != null && !handsOnly; }

    boolean fightingOrder() {
        return lastOrderFight >= body.level().getGameTime() - 1;
    }
    private DragonContact contact;
    private boolean checkedContact;
    private boolean usesNativeOrders;
    private boolean handsOnly;
    private BodyAction refusal;
    private boolean jump;

    VexBodyControl(NumenPlayer body, BodyPort port) {
        super(body);
        this.body = body;
        this.port = port;
    }

    public static VexBodyControl active() {
        return ACTIVE.get();
    }

    public boolean controls(ServerPlayer player) {
        return player == body;
    }

    public boolean controls(MinecraftServer server, String name) {
        return server == body.level().getServer() && controls(name);
    }

    public boolean controls(String name) {
        return body.getScoreboardName().equals(name);
    }

    public boolean controls(Level level) {
        return body.level() == level;
    }

    public LivingEntity target() {
        return target;
    }

    boolean aimHeldShot(LivingEntity aim) {
        if (!VexTargeting.admits(body, aim, true) || !allowAttackPermission(aim)) return false;
        target = aim;
        return true;
    }

    public DragonContact dragonContact(ServerPlayer player) {
        if (!controls(player) || !(target instanceof EnderDragon dragon)) {
            return null;
        }
        if (!checkedContact) {
            contact = DragonContact.find(body, dragon);
            checkedContact = true;
        }
        return contact;
    }

    public boolean usesNativeOrders() {
        return usesNativeOrders;
    }

    public boolean handsOnly() {
        return handsOnly;
    }

    public LivingEntity acceptNativeTarget(LivingEntity selected) {
        target = VexTargeting.admits(body, selected, true) && AutomaticThreats.canEngage(body, selected)
                && allowAttackPermission(selected) ? selected : null;
        if (target != null) lastOrderFight = body.level().getGameTime();
        return target;
    }

    BodyAction refusal() {
        return refusal;
    }

    public boolean allowTerrain(com.dwinovo.numen.api.permission.Action action) {
        return inCombat() ? Permission.judge(body, action).allowed() : allow(action);
    }

    public boolean allow(com.dwinovo.numen.api.permission.Action action) {
        Verdict verdict = Permission.judge(body, action);
        if (verdict.kind() == Verdict.Kind.ALLOW) {
            return true;
        }
        if (refusal == null) {
            refusal = verdict.kind() == Verdict.Kind.ASK
                    ? BodyAction.needsConsent(verdict.reason()) : BodyAction.denied(verdict.reason());
        }
        return false;
    }

    public void placed(BlockPos pos) {
        if (inCombat()) VexOrderTask.edited(body, pos, false);
    }

    public boolean protects(BlockPos pos, boolean breaking) {
        return (!breaking || !PlayerCombat.unrestrictedBreak(body.getUUID())) && SpawnerPolicy.protectedAt(body, pos);
    }

    public boolean crystalCombat(LivingEntity opponent) {
        return opponent instanceof ServerPlayer && target == opponent
                && (AgentAccess.enabled(body) || !Abilities.limits(body.getUUID()).contains("break"))
                && VexTargeting.admits(body, opponent, true) && allowAttackPermission(opponent);
    }

    // A tactical veto must not populate refusal, which would abort the entire attack or pause self-defense.
    public boolean canDetonate(EndCrystal crystal) {
        return CrystalBlast.canDetonate(body, crystal);
    }

    public boolean canPlaceCrystal(BlockPos base) {
        return CrystalBlast.canPlaceCrystal(body, base);
    }

    public boolean allowAttack(Entity entity) {
        if (entity instanceof EnderDragonPart part) {
            return part.parentMob == target && allowAttackPermission(target);
        }
        if (entity instanceof EndCrystal crystal) return crystalCombat(target) && canDetonate(crystal);
        return (!(entity instanceof LivingEntity) || entity == target) && allowAttackPermission(entity);
    }

    private boolean allowAttackPermission(Entity entity) {
        return allow(com.dwinovo.numen.api.permission.Action.attack(entity));
    }

    boolean run(LivingEntity attackTarget, Runnable action) {
        return run(attackTarget, false, action);
    }

    boolean run(LivingEntity attackTarget, boolean nativeOrders, Runnable action) {
        if (ACTIVE.get() != null) {
            throw new IllegalStateException("A Vex action pack already owns a Numen body on this thread");
        }
        target = attackTarget;
        usesNativeOrders = nativeOrders;
        refusal = null;
        jump = false;
        ACTIVE.set(this);
        try {
            action.run();
            if (refusal == null) {
                super.onUpdate();
            }
            float forward = getForward();
            float strafe = getStrafing();
            port.move(refusal == null ? new MoveIntent(forward > 0.05f, forward < -0.05f,
                    strafe > 0.05f, strafe < -0.05f, jump || ((VexActionPackAccess) (Object) this).strata$isHoldingJump(),
                    body.isShiftKeyDown(), body.isSprinting()) : MoveIntent.IDLE);
            return Math.abs(forward) > 0.05f || Math.abs(strafe) > 0.05f;
        } finally {
            target = null;
            contact = null;
            checkedContact = false;
            usesNativeOrders = false;
            ACTIVE.remove();
        }
    }

    void runHands(LivingEntity threat, Runnable action) {
        if (ACTIVE.get() != null) {
            throw new IllegalStateException("A Vex action pack already owns a Numen body on this thread");
        }
        target = threat;
        handsOnly = true;
        refusal = null;
        ACTIVE.set(this);
        try {
            action.run();
        } finally {
            target = null;
            handsOnly = false;
            ACTIVE.remove();
        }
    }

    @Override
    public BotPlayerActionPack start(ActionType type, Action action) {
        if (!inCombat() && TacticalSettings.combatMovementGuards() && type == ActionType.JUMP) {
            jump = true;
            // Do not let onUpdate call jumpFromGround before the Numen movement check.
            if (action != null && ((VexActionAccess) (Object) action).strata$repeats() == 1
                    && body.onGround() && !body.isPassenger()
                    && !body.isInWater() && !body.getAbilities().flying) return this;
        }
        return super.start(type, action);
    }

    @Override
    public BotPlayerActionPack stopMovement() {
        return handsOnly ? this : super.stopMovement();
    }

    void release(Runnable cleanup) {
        ACTIVE.set(this);
        target = null;
        refusal = null;
        try {
            CombatEngagement.cancelCharge(body);
            cleanup.run();
        } finally {
            try {
                super.stopAll();
                body.setJumping(false);
                body.stopUsingItem();
                port.stopAll();
            } finally {
                ACTIVE.remove();
            }
        }
    }
}
