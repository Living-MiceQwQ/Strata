package com.strata.mixin;

import com.dwinovo.numen.FailureType;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Preparation;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.nav.Feet;
import com.dwinovo.numen.nav.Trip;
import com.dwinovo.numen.nav.Walked;
import com.dwinovo.numen.nav.Walking;
import com.dwinovo.numen.pathing.api.Travel;
import com.dwinovo.numen.task.base.AbstractCompanionTask;
import com.dwinovo.numen.task.move.Arrival;
import com.dwinovo.numen.task.move.Destination;
import com.dwinovo.numen.task.move.MoveToCompanionTask;
import com.dwinovo.numen.task.move.MoveToTaskRecord;
import com.dwinovo.numen.task.move.Where;
import com.strata.pickup.PickupGoal;
import com.strata.pickup.PickupReceipt;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = MoveToCompanionTask.class, remap = false)
abstract class NumenItemWalkMixin extends AbstractCompanionTask<MoveToTaskRecord, Walked> {
    @Unique private static final int MAX_REPLANS = 4;
    @Unique private static final int MAX_PICKUP_WAIT = 105;
    @Unique private static final int PICKUP_READY_TICKS = 3;
    @Shadow private Destination destination;
    @Unique private ItemEntity strata$drop;
    @Unique private LongOpenHashSet strata$tried;
    @Unique private int strata$replans;
    @Unique private int strata$waiting;
    @Unique private int strata$ready;

    NumenItemWalkMixin(NumenPlayer body, MoveToTaskRecord record) {
        super(body, record);
    }

    @Shadow
    private void stopLean() {
        throw new AssertionError();
    }

    @Inject(method = "preparation", at = @At("RETURN"))
    private void strata$rememberDropBeforeStarting(CallbackInfoReturnable<Preparation> callback) {
        strata$rememberDrop();
    }

    @Inject(method = "onStart", at = @At("RETURN"))
    private void strata$preparePickup(CallbackInfo callback) {
        if (strata$drop == null) {
            strata$rememberDrop();
        }
        if (nav != null && strata$drop != null) {
            strata$tried = new LongOpenHashSet();
            strata$refineGoal();
        }
    }

    @Unique
    private void strata$rememberDrop() {
        if (destination != null && r.travel == Travel.WALK && r.arrival.how() == Arrival.How.BESIDE
                && r.arrival.to() instanceof Where.Mob target && target.ref().in(player.level()) instanceof ItemEntity item) {
            strata$drop = item;
        }
    }

    @Inject(method = "onTick", at = @At("HEAD"), cancellable = true)
    private void strata$verifyPickup(CallbackInfoReturnable<TaskState> callback) {
        if (strata$drop == null) {
            return;
        }
        if (strata$drop.isRemoved() || strata$drop.level() != player.level()) {
            callback.setReturnValue(((PickupReceipt) strata$drop).strata$pickedUpBy(player) ? TaskState.SUCCESS
                    : strata$failPickup("The drop is gone before you could pick it up.", FailureType.TARGET_LOST));
            return;
        }
        if (com.strata.pickup.PickupDecisions.of(player).approved(strata$drop.getUUID())
                && com.strata.pickup.PickupSweep.of(player).collecting(strata$drop.getUUID())) {
            callback.setReturnValue(strata$failPickup("Already collecting this approved item. Wait for receipt.", FailureType.UNKNOWN));
            return;
        }
        if (PickupGoal.inRange(player.getBoundingBox(), strata$drop.getBoundingBox())) {
            callback.setReturnValue(strata$waitForPickup());
        } else if (strata$waiting != 0) {
            callback.setReturnValue(strata$approachAgain(false));
        }
    }

    @Inject(method = "lean", at = @At("RETURN"), cancellable = true)
    private void strata$retryBlockedApproach(CallbackInfoReturnable<TaskState> callback) {
        if (strata$drop != null && callback.getReturnValue() == TaskState.SUCCESS) {
            callback.setReturnValue(strata$approachAgain(true));
        }
    }

    @Unique
    private TaskState strata$waitForPickup() {
        if (strata$waiting++ == 0) {
            stopLean();
            stopNav();
        }
        if (strata$drop.hasPickUpDelay()) {
            strata$ready = 0;
            if (strata$waiting <= MAX_PICKUP_WAIT) {
                return TaskState.RUNNING;
            }
            return strata$failPickup("The drop is still on pickup cooldown.", FailureType.UNKNOWN);
        }
        if (++strata$ready <= PICKUP_READY_TICKS) {
            return TaskState.RUNNING;
        }
        var inventory = player.getInventory();
        if (inventory.getFreeSlot() < 0 && inventory.getSlotWithRemainingSpace(strata$drop.getItem()) < 0) {
            return strata$failPickup("No inventory space to pick up the drop.", FailureType.NO_SPACE);
        }
        return strata$failPickup("The drop could not be picked up from within pickup range.", FailureType.UNKNOWN);
    }

    @Unique
    private TaskState strata$approachAgain(boolean blocked) {
        if (strata$replans++ >= MAX_REPLANS) {
            return strata$failPickup("Could not reach a position where you can pick up the drop.", FailureType.NO_PATH);
        }
        var feet = Feet.cell(player);
        // A stand rejected for the old location can work again when the drop moves.
        if (!destination.toward().equals(strata$drop.blockPosition())) {
            strata$tried.clear();
        } else if (blocked) {
            Feet stand = Feet.of(player);
            strata$tried.add((stand == null ? feet : stand.node()).asLong());
        }
        stopNav();
        destination = Destination.of(player, r.arrival, feet);
        nav = Trip.to(player, destination.goal(), Walking.spec(player.level()), destination.toward());
        strata$refineGoal();
        strata$waiting = 0;
        strata$ready = 0;
        return TaskState.RUNNING;
    }

    @Unique
    private void strata$refineGoal() {
        PickupGoal goal = new PickupGoal(destination.goal(), strata$drop.getBoundingBox(), strata$tried, strata$drop.getUUID());
        nav.retarget(goal, destination.toward());
    }

    @Unique
    private TaskState strata$failPickup(String reason, FailureType type) {
        fail(reason, type);
        return TaskState.FAILED;
    }
}
