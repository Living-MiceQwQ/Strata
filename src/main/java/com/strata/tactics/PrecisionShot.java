package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.strata.StrataMod;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;

/** One explicitly delegated shot. No weapon selection or input writes during feasibility checks. */
final class PrecisionShot {
    private NumenPlayer shooter;
    private ItemStack held;
    private int slot, draw;
    private long started, impact, retry;
    private boolean loading;

    boolean busy(long now) { return shooter != null || now < impact; }

    boolean start(NumenPlayer body, Entity target) {
        long now = body.level().getGameTime();
        if (now < retry || !body.onGround() || body.isUsingItem() || body.distanceTo(target) > 120) return false;
        retry = now + 8;
        slot = RangedSupport.available(body);
        if (slot < 0) return false;
        held = body.getInventory().getItem(slot);
        boolean bow = held.getItem() instanceof BowItem;
        if (!bow && !(held.getItem() instanceof CrossbowItem)) return false;
        var plan = ArrowSolver.precision(body, target, held, bow ? ArrowSolver.BOW_DRAWS : new int[]{0});
        if (plan == null) return false;
        shooter = body;
        draw = plan.draw();
        started = now;
        return true;
    }

    void cancel() {
        if (shooter != null && loading && shooter.getUseItem() == held) shooter.stopUsingItem();
        shooter = null;
        loading = false;
        impact = 0;
    }

    boolean tick(NumenPlayer body, Entity target) {
        long now = body.level().getGameTime();
        if (shooter == null) return now < impact;
        if (body != shooter || !body.onGround() || !target.isAlive() || now - started > 60
                || CombatTargets.of(target) != CombatTargets.NORMAL
                || !Permission.judge(body, Action.attack(target)).allowed()) {
            cancel();
            return false;
        }
        body.controls().stop();
        if (!loading) {
            body.hotbar().hold(slot);
            if (!ItemStack.isSameItemSameComponents(body.getMainHandItem(),held)) {
                cancel();
                return true;
            }
            held = body.getMainHandItem();
            loading = true;
            if (draw > 0 || !CrossbowItem.isCharged(held)) {
                body.gameMode.useItem(body,body.level(),held,InteractionHand.MAIN_HAND);
                return true;
            }
        }
        if (held != body.getMainHandItem() || (draw > 0 || !CrossbowItem.isCharged(held)) && body.getUseItem() != held) {
            cancel();
            return true;
        }
        if (draw == 0 && !CrossbowItem.isCharged(held)) {
            if (body.getTicksUsingItem() >= CrossbowItem.getChargeDuration(held, body)) body.releaseUsingItem();
            return true;
        }
        if (draw > 0 && body.getTicksUsingItem() < draw) return true;
        int actual = draw == 0 ? 0 : Math.min(20,body.getTicksUsingItem());
        var plan = ArrowSolver.precision(body, target, held, new int[]{actual});
        if (plan != null && RangedSupport.enabled(body) && RangedSupport.usable(body, held)) {
            body.look().at(plan.aim().lookPoint());
            if (plan.clear(body.getViewVector(1))
                    && (!(target instanceof EndCrystal crystal) || CrystalBlast.canDetonate(body,crystal))) {
                if (actual > 0) body.releaseUsingItem();
                else body.gameMode.useItem(body,body.level(),held,InteractionHand.MAIN_HAND);
                impact = now + (long)Math.ceil(plan.aim().travelTicks()) + 2;
                StrataMod.LOG.info("[strata-shot] body={} target={} draw={} eta={}",body.getScoreboardName(),target.getUUID(),actual,impact);
                shooter = null;
                loading = false;
                return true;
            }
        }
        cancel();
        return true;
    }
}
