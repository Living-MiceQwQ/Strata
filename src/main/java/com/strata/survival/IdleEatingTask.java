package com.strata.survival;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskState;
import com.strata.StrataMod;
import com.strata.body.BodySchedule;
import com.strata.navigation.ThreatField;
import com.strata.tactics.TacticalSettings;
import com.strata.tactics.VexOrderTask;
import com.dwinovo.numen.api.entity.Controls;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;

/** Uses vanilla item consumption beside movement or while idle. */
public final class IdleEatingTask implements Task {
    private static final int HUNGRY = 10;
    private static final int RETRY_DELAY = 20;

    private int nextSlot = -1;
    private ItemStack nextFood = ItemStack.EMPTY;
    private ItemStack eating = ItemStack.EMPTY;
    private long retryAt = Long.MIN_VALUE;

    public static IdleEatingTask forBody(NumenPlayer body) {
        return body.state(IdleEatingTask.class, IdleEatingTask::new);
    }

    public void whileWalking(NumenPlayer body) {
        var keys = body.controls();
        boolean emergencyHeal = isEmergency(body);
        if ((emergencyHeal || (!BodySchedule.of(body).combat() && !VexOrderTask.attacking(body)))
                && (keys.held(Controls.Key.FORWARD) || keys.held(Controls.Key.BACK)
                    || keys.held(Controls.Key.LEFT) || keys.held(Controls.Key.RIGHT))
                && !keys.held(Controls.Key.SNEAK) && !body.mouse().digging() && canRun(body)) {
            tick(body);
        }
    }

    private static boolean isEmergency(NumenPlayer body) {
        return body.getHealth() <= 8.0f && (body.hurtTime > 0
                || ThreatField.takingHeavyDamage(body)
                || ThreatField.insideHarmfulCloud(body)
                || body.isOnFire()
                || body.hasEffect(MobEffects.POISON)
                || body.hasEffect(MobEffects.WITHER));
    }

    @Override
    public boolean canRun(NumenPlayer body) {
        if (!TacticalSettings.healingEnabled() || body.isCreative() || body.isSpectator() || body.isSleeping()) {
            return false;
        }
        if (usingMeal(body)) {
            return true;
        }
        int hunger = body.getFoodData().getFoodLevel();
        boolean emergency = isEmergency(body);
        if (!emergency && (body.level().getGameTime() < retryAt || (body.getHealth() >= body.getMaxHealth() && hunger > HUNGRY))) {
            return false;
        }

        var inventory = body.getInventory().getNonEquipmentItems();
        nextSlot = SurvivalFood.select(inventory, hunger, body.getFoodData().getSaturationLevel(),
                starvationCanHurt(body, hunger), emergency);
        nextFood = nextSlot < 0 ? ItemStack.EMPTY : inventory.get(nextSlot).copyWithCount(1);
        return nextSlot >= 0;
    }

    @Override
    public TaskState tick(NumenPlayer body) {
        if (usingMeal(body)) {
            return TaskState.RUNNING;
        }
        eating = ItemStack.EMPTY;
        if (nextSlot < 0 || body.isUsingItem()
                || !ItemStack.isSameItemSameComponents(body.getInventory().getItem(nextSlot), nextFood)) {
            return TaskState.RUNNING;
        }

        body.hotbar().hold(nextSlot);
        ItemStack held = body.getMainHandItem();
        if (ItemStack.isSameItemSameComponents(held, nextFood)) {
            body.gameMode.useItem(body, body.level(), held, InteractionHand.MAIN_HAND);
            eating = nextFood;
        }
        if (usingMeal(body)) {
            StrataMod.LOG.info("[strata-food] {} eating {} (hp={}, hunger={})",
                    body.getScoreboardName(), BuiltInRegistries.ITEM.getKey(held.getItem()),
                    body.getHealth(), body.getFoodData().getFoodLevel());
        } else {
            eating = ItemStack.EMPTY;
            retryAt = body.level().getGameTime() + RETRY_DELAY;
        }
        return TaskState.RUNNING;
    }

    @Override
    public void stop(NumenPlayer body, StopReason why) {
        if (why == StopReason.PREEMPTED && BodySchedule.of(body).preservesMeal(body)) {
            return;
        }
        if (usingMeal(body)) {
            body.stopUsingItem();
        }
        eating = ItemStack.EMPTY;
        nextFood = ItemStack.EMPTY;
        nextSlot = -1;
    }

    private boolean usingMeal(NumenPlayer body) {
        return !eating.isEmpty() && body.isUsingItem() && body.getUsedItemHand() == InteractionHand.MAIN_HAND
                && ItemStack.isSameItemSameComponents(body.getUseItem(), eating);
    }

    static boolean starvationCanHurt(NumenPlayer body, int hunger) {
        if (hunger != 0) {
            return false;
        }
        return switch (body.level().getDifficulty()) {
            case HARD -> true;
            case NORMAL -> body.getHealth() > 1;
            case EASY -> body.getHealth() > 10;
            case PEACEFUL -> false;
        };
    }

    @Override
    public String name() {
        return "strata.idle_eat";
    }
}
