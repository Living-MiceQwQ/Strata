package com.strata.body;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.task.chain.FleeChain;
import com.dwinovo.numen.task.chain.MobDefenseChain;
import com.strata.tactics.VexCombatChain;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;

/** Records the control selected for this tick and whether walking actually drove the body. */
public final class BodySchedule {
    private long walkingAt = Long.MIN_VALUE;
    private boolean retreating;
    private boolean combat;
    private boolean selecting;
    private boolean preserveMeal;
    private ItemStack retreatMeal = ItemStack.EMPTY;

    public static BodySchedule of(NumenPlayer body) {
        return body.state(BodySchedule.class, BodySchedule::new);
    }

    public void selected(NumenPlayer body, Task task) {
        boolean leavingRetreat = retreating;
        selecting = true;
        retreating = task instanceof FleeChain;
        combat = retreating || task instanceof VexCombatChain || task instanceof MobDefenseChain;
        preserveMeal = retreating || leavingRetreat;
        if (retreatMeal != body.getUseItem()) {
            retreatMeal = ItemStack.EMPTY;
        }
        walkingAt = Long.MIN_VALUE;
    }

    public void walked(NumenPlayer body) {
        walkingAt = body.level().getGameTime();
    }

    public boolean walking(NumenPlayer body) {
        return walkingAt == body.level().getGameTime();
    }

    public boolean combat() {
        return combat;
    }

    public boolean preservesMeal(NumenPlayer body) {
        return selecting && eating(body) && (preserveMeal || retreatMeal == body.getUseItem());
    }

    public static boolean eating(NumenPlayer body) {
        return body.isUsingItem() && body.getUseItem().has(DataComponents.FOOD);
    }

    public void finishTick(NumenPlayer body) {
        if (retreating && eating(body)) {
            retreatMeal = body.getUseItem();
        }
        selecting = false;
    }
}
