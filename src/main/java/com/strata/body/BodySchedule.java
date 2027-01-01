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
    private static final net.minecraft.resources.Identifier SHIELD_SLOW =
            net.minecraft.resources.Identifier.withDefaultNamespace("vexbot_shield_slow");
    private long walkingAt = Long.MIN_VALUE;
    private boolean retreating;
    private boolean combat;
    private boolean emergency;
    private String equipment = "";
    private String owner="";
    private long handoffUntil;
    public String owner() { return owner; }
    public boolean emergency() { return emergency; }
    private boolean selecting;
    private boolean preserveMeal;
    private ItemStack retreatMeal = ItemStack.EMPTY;

    public static BodySchedule of(NumenPlayer body) {
        return body.state(BodySchedule.class, BodySchedule::new);
    }

    public void selected(NumenPlayer body, Task task) {
        String selected=task==null ? "idle" : task.getClass().getSimpleName();
        if (!owner.equals(selected)) {
            var job = com.dwinovo.numen.api.task.CompanionTickDispatcher.currentTaskFor(body.getUUID());
            com.strata.StrataMod.LOG.info("[strata-body] body={} uuid={} tick={} from={} to={} hp={} job={}",
                    body.getScoreboardName(), body.getUUID(), body.level().getGameTime(), owner,selected,body.getHealth(),
                    job==null ? "-" : job.publicId()+"/"+job.getToolName());
            handoffUntil=body.level().getGameTime()+4;
            owner=selected;
        }
        emergency=task instanceof com.strata.tactics.BlastAvoidanceChain
                || task instanceof com.strata.survival.FireEscapeChain
                || task instanceof com.strata.tactics.ProjectileDefenseChain
                || selected.equals("BreathChain") || selected.contains("Fall") || task instanceof com.dwinovo.numen.task.chain.MLGChain;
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

    public boolean continuingCombat(NumenPlayer body) {
        return selecting && (owner.equals("VexCombatChain")
                || owner.equals("SlotProxy") && com.strata.tactics.VexOrderTask.attacking(body));
    }

    public boolean preservesMeal(NumenPlayer body) {
        return selecting && eating(body) && (preserveMeal || retreatMeal == body.getUseItem());
    }

    public static boolean eating(NumenPlayer body) {
        return body.isUsingItem() && body.getUseItem().has(DataComponents.FOOD);
    }

    public void finishTick(NumenPlayer body) {
        com.strata.navigation.FlightControl.of(body).settle(body);
        com.strata.survival.AirRescue.of(body).remember(body);
        if (combat) com.strata.tactics.SpawnerPolicy.of(body).observe(body);
        if (retreating && eating(body)) {
            retreatMeal = body.getUseItem();
        }
        var speed = body.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
        if (speed != null && speed.removeModifier(SHIELD_SLOW))
            com.strata.StrataMod.LOG.info("[strata-body] removed legacy shield penalty owner={}", owner);
        var job = com.dwinovo.numen.api.task.CompanionTickDispatcher.currentTaskFor(body.getUUID());
        String hands = body.getInventory().getSelectedSlot() + "/" + body.getMainHandItem().getItem()
                + "/" + body.getOffhandItem().getItem() + "/" + body.getUseItem().getItem()
                + (body.getMainHandItem().is(net.minecraft.world.item.Items.CROSSBOW)
                    && net.minecraft.world.item.CrossbowItem.isCharged(body.getMainHandItem()) ? "/loaded" : "");
        if (!hands.equals(equipment)) {
            com.strata.StrataMod.LOG.info("[strata-hands] body={} uuid={} tick={} controller={} job={} target={} from={} to={}",
                    body.getScoreboardName(), body.getUUID(), body.level().getGameTime(), owner,
                    job == null ? "-" : job.publicId(), com.strata.tactics.CombatEngagement.of(body).activeTarget(), equipment, hands);
            equipment = hands;
        }
        boolean fighting = combat || owner.equals("VexIdleTask") || owner.equals("ProjectileDefenseChain")
                || owner.equals("SlotProxy") && job instanceof com.strata.tactics.VexOrderRecord;
        if (owner.equals("VexCombatChain") || owner.equals("SlotProxy") &&
                (com.strata.tactics.VexOrderTask.attacking(body) || com.strata.tactics.VexDriver.fightingOrder(body))) {
            selecting = false;
            return;
        }
        if (fighting ? com.strata.tactics.TacticalSettings.combatMovementGuards()
                : walking(body) || body.controls().held(com.dwinovo.numen.api.entity.Controls.Key.JUMP))
            com.strata.tactics.Footing.guard(body);
        else if (fighting || body.level().getGameTime()<=handoffUntil)
            com.strata.tactics.Footing.guardCliff(body);
        selecting = false;
    }
}
