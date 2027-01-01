package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskSelector;
import com.strata.pickup.PickupSweep;
import com.strata.survival.IdleEatingTask;
import com.strata.tactics.TacticalSettings;
import com.strata.tactics.VexIdleTask;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(value = TaskSelector.class, remap = false)
abstract class VexIdleSelectionMixin {

    // Keep explicit actions and jobs. Idle poses, rescue and survival reflexes must not move an observer.
    @Inject(method = "select", at = @At("HEAD"), cancellable = true)
    private static void strata$observer(List<Task> reflexes, Task sync, Task current, List<Task> idle,
                                        NumenPlayer body, CallbackInfoReturnable<Task> callback) {
        if (body.isAlive() && !body.isCreative() && !body.isSpectator() && TacticalSettings.enabled()
                && (!body.isUnderWater() || body.getAirSupply() > 40)
                && (!body.isInLava() || body.fireImmune() || body.hasEffect(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE)
                    || body.getHealth() + body.getAbsorptionAmount() > 8)) {
            // Decide before canRun: some reflexes equip items while bidding.
            var record = com.dwinovo.numen.api.task.CompanionTickDispatcher.currentTaskFor(body.getUUID());
            if (current != null && record instanceof com.strata.tactics.VexOrderRecord order
                    && (order.attacks() || com.strata.tactics.VexDriver.fightingOrder(body)) && current.canRun(body)) {
                callback.setReturnValue(strata$rescue(body, reflexes, current));
                return;
            }
            if (reflexes != null) for (Task task : reflexes) {
                if (task instanceof com.strata.tactics.VexCombatChain defense
                        && defense.engaged() && defense.canRun(body)) {
                    callback.setReturnValue(strata$rescue(body, reflexes, defense));
                    return;
                }
            }
        }
        if (body.isCreative() || body.isSpectator()) {
            callback.setReturnValue(sync != null && sync.canRun(body) ? sync :
                    current != null && current.canRun(body) ? current : null);
        }
    }

    @org.spongepowered.asm.mixin.Unique
    private static Task strata$rescue(NumenPlayer body, List<Task> reflexes, Task combat) {
        if (reflexes==null || body.onGround() || body.isInWater() || body.isInLava()) return combat;
        var fall = com.strata.navigation.FallRescue.of(body);
        fall.combat(body);
        for (var task : reflexes) {
            if (task instanceof com.dwinovo.numen.task.chain.MLGChain && task.canRun(body) && fall.overriding())
                return task;
        }
        return combat;
    }

    @Inject(method = "select", at = @At("RETURN"), cancellable = true)
    private static void strata$vexIdle(List<Task> reflexes, Task sync, Task current, List<Task> idle,
                                       NumenPlayer body, CallbackInfoReturnable<Task> callback) {
        if (body.isCreative() || body.isSpectator()) return;
        if (com.dwinovo.numen.api.task.CompanionTickDispatcher.currentTaskFor(body.getUUID())
                instanceof com.strata.tactics.VexOrderRecord) return;
        Task selected = callback.getReturnValue();
        boolean idleSlot = selected == null || (idle != null && idle.contains(selected));
        // Eating/healing always takes strict priority over automatic pickup.
        if (sync == null && current == null && TacticalSettings.enabled() && idleSlot) {
            IdleEatingTask eating = IdleEatingTask.forBody(body);
            if (eating.canRun(body)) {
                callback.setReturnValue(eating);
                return;
            }
        }
        if (sync == null && (selected == null || selected == current || idle != null && idle.contains(selected))) {
            PickupSweep pickup = PickupSweep.of(body);
            if (com.strata.agent.Abilities.pickup(body) && pickup.canRun(body)) {
                callback.setReturnValue(pickup);
                return;
            }
        }
        if (sync != null || current != null || !TacticalSettings.enabled() || selected != null) {
            return;
        }
        VexIdleTask standby = VexIdleTask.forBody(body);
        if (standby.canRun(body)) {
            callback.setReturnValue(standby);
        }
    }
}
