package com.strata.mixin;

import com.dwinovo.numen.FailureType;
import com.dwinovo.numen.PlayerInv;
import com.dwinovo.numen.api.entity.Hotbar;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.survival.SurvivalFood;
import com.dwinovo.numen.api.entity.Stacks;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.task.base.AbstractCompanionTask;
import com.dwinovo.numen.task.base.Precondition;
import com.dwinovo.numen.task.inventory.EatCompanionTask;
import com.dwinovo.numen.task.inventory.EatItemTaskRecord;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

@Mixin(value = EatCompanionTask.class, remap = false)
abstract class NumenEatTaskMixin extends AbstractCompanionTask<EatItemTaskRecord, EatCompanionTask.Ate> {
    @Shadow private int beforeCount;
    @Shadow private float beforeHp;
    @Shadow private String doneMessage;
    @Shadow private static String fmt(float value) { throw new AssertionError(); }
    @Unique private ItemStack strata$meal = ItemStack.EMPTY;
    @Unique private int strata$mealCount;
    @Unique private boolean strata$consumed;
    @Unique private boolean strata$drinking;

    private NumenEatTaskMixin(NumenPlayer player, EatItemTaskRecord record) {
        super(player, record);
    }

    @Inject(method = "refusal", at = @At("HEAD"), cancellable = true)
    private static void strata$allowDrinkables(boolean hasHunger, int count, net.minecraft.world.item.Item item,
                                               String label, CallbackInfoReturnable<Precondition.Failure> callback) {
        if (count <= 0) {
            callback.setReturnValue(new Precondition.Failure("No " + label + " in inventory.", FailureType.NO_MATERIAL));
            return;
        }
        ItemStack sample = new ItemStack(item);
        boolean isFood = sample.has(DataComponents.FOOD);
        boolean isConsumable = sample.has(DataComponents.CONSUMABLE);
        if (!isFood && !isConsumable) {
            callback.setReturnValue(new Precondition.Failure(label + " cannot be eaten or drunk.", FailureType.UNKNOWN));
            return;
        }
        if (isFood && !hasHunger) {
            callback.setReturnValue(new Precondition.Failure("Hunger is disabled; cannot eat " + label + ".", FailureType.UNKNOWN));
            return;
        }
        callback.setReturnValue(null);
    }

    @Inject(method = "preconditions", at = @At("RETURN"), cancellable = true)
    private void strata$checkFullBeforeAccepting(CallbackInfoReturnable<List<Precondition>> callback) {
        List<Precondition> checks = new ArrayList<>(callback.getReturnValue());
        checks.add(() -> {
            var inventory = player.getInventory();
            ItemStack stack = Stacks.pick(inventory, r.item).map(pick -> inventory.getItem(pick.slot()))
                    .orElse(player.getOffhandItem());
            var food = stack.get(DataComponents.FOOD);
            return food != null && !player.canEat(food.canAlwaysEat())
                    ? new Precondition.Failure("Already full. Kept the " + r.label + ".", FailureType.UNKNOWN) : null;
        });
        callback.setReturnValue(checks);
    }

    @Inject(method = "onStart", at = @At("HEAD"), cancellable = true)
    private void strata$recordMeal(CallbackInfo callback) {
        beforeHp = player.getHealth();
        callback.cancel();
    }

    @Inject(method = "onTick", at = @At("HEAD"), cancellable = true)
    private void strata$eatOnlyRequestedFood(CallbackInfoReturnable<TaskState> callback) {
        if (strata$consumed || strata$mealTaken()) {
            callback.setReturnValue(strata$finishMeal());
        } else if (strata$usingMeal()) {
            callback.setReturnValue(TaskState.RUNNING);
        } else if (!strata$meal.isEmpty()) {
            callback.setReturnValue(strata$refused((strata$drinking ? "Drinking " : "Eating ") + r.label + " was interrupted."));
        } else if (player.isUsingItem()) {
            callback.setReturnValue(TaskState.RUNNING);
        } else {
            callback.setReturnValue(strata$startMeal());
        }
    }

    @Unique
    private TaskState strata$startMeal() {
        if (player.hotbar().grip(r.item).hand() == InteractionHand.OFF_HAND) {
            player.hotbar().hold(Hotbar.OFFHAND);
        }
        ItemStack held = player.getMainHandItem();
        var food = held.get(DataComponents.FOOD);
        var consumable = held.get(DataComponents.CONSUMABLE);
        if (!held.is(r.item) || (food == null && consumable == null)) {
            return strata$refused("Could not hold " + r.label + " in the main hand.");
        }
        if (food != null) {
            if (!SurvivalFood.safeToEat(player, held)) {
                return strata$refused("Avoiding unsafe food: " + r.label + ".");
            }
            if (!player.canEat(food.canAlwaysEat())) {
                return strata$refused("Already full. Kept the " + r.label + ".");
            }
        }
        strata$drinking = (food == null);
        strata$meal = held;
        strata$mealCount = held.getCount();
        beforeCount = PlayerInv.count(player.getInventory(), r.item);
        player.gameMode.useItem(player, player.level(), held, InteractionHand.MAIN_HAND);
        if (strata$mealTaken()) {
            return strata$finishMeal();
        }
        return strata$usingMeal() ? TaskState.RUNNING : strata$refused("Could not consume " + r.label + ".");
    }

    @Unique
    private boolean strata$mealTaken() {
        return strata$mealCount > 0 && (!strata$meal.is(r.item)
                || strata$meal.getCount() < strata$mealCount
                || PlayerInv.count(player.getInventory(), r.item) < beforeCount);
    }

    @Unique
    private TaskState strata$finishMeal() {
        float healed = player.getHealth() - beforeHp;
        doneMessage = (strata$drinking ? "drank " : "ate ") + r.label
                + (healed > 0 ? " — HP " + fmt(player.getHealth()) + " (+" + fmt(healed) + ")" : "");
        return TaskState.SUCCESS;
    }

    @Unique
    private TaskState strata$refused(String message) {
        fail(message, FailureType.UNKNOWN);
        return TaskState.FAILED;
    }

    @Unique
    private boolean strata$usingMeal() {
        return !strata$meal.isEmpty() && player.isUsingItem() && player.getUsedItemHand() == InteractionHand.MAIN_HAND
                && player.getUseItem() == strata$meal;
    }

    @Override
    public void stop(NumenPlayer body, StopReason reason) {
        strata$releaseMeal();
        super.stop(body, reason);
    }

    @Inject(method = "cleanup", at = @At("HEAD"), cancellable = true)
    private void strata$releaseOnlyMeal(CallbackInfo callback) {
        strata$releaseMeal();
        callback.cancel();
    }

    @Unique
    private void strata$releaseMeal() {
        strata$consumed |= strata$mealTaken();
        if (strata$usingMeal()) {
            player.stopUsingItem();
        }
        strata$meal = ItemStack.EMPTY;
        strata$mealCount = 0;
    }
}
