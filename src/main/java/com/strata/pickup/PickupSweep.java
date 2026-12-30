package com.strata.pickup;

import com.strata.mixin.AbstractArrowAccess;
import com.strata.navigation.PlannedWater;
import com.dwinovo.numen.api.entity.Controls;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.api.sdk.EntityRef;
import com.dwinovo.numen.api.task.CompanionTickDispatcher;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.nav.Feet;
import com.dwinovo.numen.nav.Trip;
import com.dwinovo.numen.pathing.api.Travel;
import com.dwinovo.numen.nav.Walking;
import com.dwinovo.numen.task.move.Arrival;
import com.dwinovo.numen.task.move.Destination;
import com.dwinovo.numen.task.move.MoveToTaskRecord;
import com.dwinovo.numen.task.move.Where;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** One bounded pickup detour at a time. The original Numen task stays in its own slot. */
public final class PickupSweep implements Task {
    private static final int SCAN_INTERVAL = 5;
    private static final int RETRY_TICKS = 200;
    private final Map<UUID, Long> blockedUntil = new HashMap<>();
    private final PickupSources.Batch batch;
    private Entity target;
    private BlockPos planned;
    private Trip route;
    private long nextScan;
    private long deadline;
    private final Map<UUID, Long> deadlines = new HashMap<>();
    private final Map<UUID, Integer> interruptions = new HashMap<>();
    private Object level;
    private int leaning;
    private int closeTicks;

    public PickupSweep(PickupSources.Batch batch) {
        this.batch = batch;
    }

    public static PickupSweep of(NumenPlayer body) {
        return body.state(PickupSweep.class, () -> new PickupSweep(null));
    }

    private static ItemStack pickupStack(Entity entity) {
        if (entity instanceof ItemEntity item) {
            return item.getItem();
        }
        if (entity instanceof AbstractArrow arrow) {
            return ((AbstractArrowAccess) arrow).strata$pickupItemStackOrigin();
        }
        return ItemStack.EMPTY;
    }

    private static boolean isRequested(NumenPlayer body, Entity entity) {
        if (entity instanceof ItemEntity item) {
            PickupOrigin origin = ((PickupReceipt) item).strata$origin();
            return origin.requested() && body.getUUID().equals(origin.actor());
        }
        return false;
    }

    private static boolean canDetour(NumenPlayer body) {
        var record = CompanionTickDispatcher.currentTaskFor(body.getUUID());
        if (record == null) return true;
        if (record instanceof MoveToTaskRecord walk) {
            // Never preempt airborne, falling, jumping, or climbing travel.
            if (!body.onGround() || body.onClimbable() || Math.abs(body.getDeltaMovement().y) > 0.08) return false;
            if (walk.travel == Travel.WALK && !(walk.arrival.to() instanceof Where.Mob)) {
                try {
                    Feet feet = Feet.of(body);
                    if (feet != null && feet.in(Destination.of(body, walk.arrival, feet.node()).goal())) return false;
                } catch (IllegalArgumentException | ApiError invalid) { return false; }
            }
            return walk.travel == Travel.WALK && !(walk.arrival.to() instanceof Where.Mob);
        }
        // The previous hunt has ended and the next one has not started.
        return "strata.vex.attack".equals(record.getToolName()) && record.getStartedGameTime() < 0;
    }

    public boolean collecting(UUID id) {
        return target != null && route != null && target.getUUID().equals(id);
    }

    public boolean paused(NumenPlayer body) {
        return !body.onGround() && !body.isInWater() || body.isUsingItem() || body.isPassenger()
                || body.containerMenu != body.inventoryMenu || body.isUnderWater() || PlannedWater.active(body);
    }

    @Override public boolean canRun(NumenPlayer body) {
        if (com.strata.agent.ProgramControl.of(body).blocked()) return false;
        // Eating/healing always outranks automatic pickup at any HP.
        if (batch == null && com.strata.survival.IdleEatingTask.forBody(body).canRun(body)) return false;
        if (batch == null && target == null && body.level().getGameTime() < nextScan && level == body.level()) return false;
        if (!body.isAlive() || body.isSpectator() || body.isPassenger() || body.isSleeping()
                || PlannedWater.active(body) || body.isUnderWater() || body.isInLava() || body.isOnFire() || body.isFallFlying()
                || body.containerMenu != body.inventoryMenu || body.isUsingItem()
                || batch == null && !canDetour(body)) return false;
        long now = body.level().getGameTime();
        if (level != body.level()) {
            level = body.level();
            deadlines.clear();
            interruptions.clear();
            blockedUntil.clear();
            clear(body, false);
        }
        if (com.strata.navigation.ReturnRisk.of(body).exposed(body)) return false;
        if (target != null && valid(body, target) && now < deadline) return true;
        if (target != null) clear(body, !target.isRemoved() && now >= deadline);
        if (!body.onGround() && !body.isInWater() || now < nextScan) return false;

        // Check freshly generated loot before a sequence of hunts moves on.
        if (batch == null) nextScan = now + SCAN_INTERVAL;
        blockedUntil.values().removeIf(until -> until <= now);
        deadlines.entrySet().removeIf(entry -> {
            if (entry.getValue() > now) return false;
            interruptions.remove(entry.getKey());
            blockedUntil.put(entry.getKey(),now + RETRY_TICKS);
            return true;
        });
        var needs = PickupNeeds.of(body);
        if (batch == null) PickupDecisions.of(body).candidates(body, item -> consider(body, needs, item));
        if (batch == null) {
            var box = body.getBoundingBox().inflate(PickupOrigin.RADIUS);
            for (var item : body.level().getEntitiesOfClass(ItemEntity.class, box)) {
                consider(body, needs, item);
            }
            for (var arrow : body.level().getEntitiesOfClass(AbstractArrow.class, box)) {
                consider(body, needs, arrow);
            }
        }
        for (UUID id : PickupSources.owned(body)) {
            if (body.level().getEntity(id) instanceof ItemEntity item) consider(body, needs, item);
        }
        if (target == null) return false;
        deadline = deadlines.computeIfAbsent(target.getUUID(), id ->
                now + (PickupDecisions.of(body).approved(id) ? 6000 : 400));
        return true;
    }

    private void consider(NumenPlayer body, PickupList needs, Entity candidate) {
        if (candidate == target || blockedUntil.containsKey(candidate.getUUID()) || !valid(body, candidate)) return;
        boolean requested = isRequested(body, candidate);
        boolean selected = target != null && isRequested(body, target);
        if (selected && !requested) return;
        ItemStack candStack = pickupStack(candidate);
        ItemStack targetStack = target == null ? ItemStack.EMPTY : pickupStack(target);
        if (target == null || requested && !selected || needs.rule(candStack.getItem()).prefer(body.distanceToSqr(candidate),
                needs.rule(targetStack.getItem()), body.distanceToSqr(target))) {
            target = candidate;
        }
    }

    private boolean valid(NumenPlayer body, Entity entity) {
        if (entity instanceof ItemEntity item) {
            return validItem(body, item);
        }
        if (entity instanceof AbstractArrow arrow) {
            return validArrow(body, arrow);
        }
        return false;
    }

    private boolean validItem(NumenPlayer body, ItemEntity item) {
        PickupReceipt receipt = (PickupReceipt) item;
        if (item.level() != body.level() || !item.isAlive() || !receipt.strata$availableTo(body)
                || item.isInLava() || item.isOnFire() || item.getItem().isEmpty()
                || item.getInBlockState().is(BlockTags.FIRE)) return false;
        if (batch != null && batch != receipt.strata$batch()) return false;
        var inv = body.getInventory();
        var decisions = PickupDecisions.of(body);
        if (decisions.skipped(item.getUUID())) return false;
        return (decisions.approved(item.getUUID()) || receipt.strata$origin().pursue(body.getUUID(), body.distanceToSqr(item),
                PickupNeeds.of(body).wants(item.getItem(), inv.getNonEquipmentItems())))
                && (inv.getFreeSlot() >= 0 || inv.getSlotWithRemainingSpace(item.getItem()) >= 0);
    }

    private boolean validArrow(NumenPlayer body, AbstractArrow arrow) {
        if (batch != null || arrow.level() != body.level() || !arrow.isAlive() || arrow.isRemoved()
                || arrow.pickup != AbstractArrow.Pickup.ALLOWED
                || !((AbstractArrowAccess) arrow).strata$isInGround()
                || arrow.isInLava() || arrow.isOnFire()
                || arrow.getInBlockState().is(BlockTags.FIRE)
                || body.distanceToSqr(arrow) > PickupOrigin.RADIUS * PickupOrigin.RADIUS) return false;
        ItemStack stack = pickupStack(arrow);
        if (stack.isEmpty()) return false;
        var inv = body.getInventory();
        var decisions = PickupDecisions.of(body);
        if (decisions.skipped(arrow.getUUID())) return false;
        return PickupNeeds.of(body).wants(stack, inv.getNonEquipmentItems())
                && (inv.getFreeSlot() >= 0 || inv.getSlotWithRemainingSpace(stack) >= 0);
    }

    @Override public TaskState tick(NumenPlayer body) {
        if (target == null || !valid(body, target)) {
            clear(body, false);
            return TaskState.RUNNING;
        }
        if (PickupGoal.inRange(body.getBoundingBox(), target.getBoundingBox())) {
            stopRoute();
            if (target instanceof AbstractArrow) {
                // Vanilla AbstractArrow.playerTouch requires direct bounding-box overlap.
                if (++leaning > 12) {
                    clear(body, true);
                } else {
                    body.look().faceToward(target.getX(), target.getZ());
                    body.controls().press(Controls.Key.FORWARD);
                    body.controls().release(Controls.Key.SPRINT);
                }
                return TaskState.RUNNING;
            }
            body.controls().stop();
            // Arrival alone is not a pickup. Wait for vanilla playerTouch (and Numen's receipt).
            if (target instanceof ItemEntity item && !item.hasPickUpDelay() && ++closeTicks > 4) clear(body, true);
            return TaskState.RUNNING;
        }
        closeTicks = 0;
        if (route == null || !target.blockPosition().equals(planned)) {
            stopRoute();
            try {
                var arrival = Arrival.to(new Where.Mob(EntityRef.of(target)), null);
                var destination = Destination.of(body, arrival, Feet.cell(body));
                var goal = new PickupGoal(destination.goal(), target.getBoundingBox(), LongSet.of(), target.getUUID());
                planned = target.blockPosition();
                route = Trip.to(body, goal, Walking.spec(body.level()).edit().consent(false).build(), planned);
                leaning = 0;
            } catch (ApiError | IllegalArgumentException lost) {
                clear(body, true);
                return TaskState.RUNNING;
            }
        }
        switch (route.tick()) {
            case FAILED -> {
                boolean asked = PickupDecisions.of(body).skipped(target.getUUID());
                if (asked) deadlines.remove(target.getUUID());
                clear(body, !asked);
            }
            case ARRIVED -> {
                if (++leaning > 12 || body.distanceToSqr(target) > 9) {
                    clear(body, true);
                } else {
                    body.look().faceToward(target.getX(), target.getZ());
                    body.controls().press(Controls.Key.FORWARD);
                    body.controls().release(Controls.Key.SPRINT);
                }
            }
            case RUNNING -> {}
        }
        return TaskState.RUNNING;
    }

    private void stopRoute() {
        if (route != null) {
            int dug = 0, placed = 0;
            for (var report : route.stop()) for (var edit : report.ledger().entries()) {
                if (edit instanceof com.dwinovo.numen.pathing.drive.EditLedger.Dug) dug++;
                if (edit instanceof com.dwinovo.numen.pathing.drive.EditLedger.Placed) placed++;
            }
            com.strata.StrataMod.LOG.info("[strata-pickup] item={} at={} status={} dug={} placed={} reason={}",
                    target == null ? null : target.getUUID(),planned,route.status(),dug,placed,route.failReason());
        }
        route = null;
    }

    private void clear(NumenPlayer body, boolean blocked) {
        stopRoute();
        if (target != null && blocked) {
            PickupDecisions.of(body).abandoned(body,target.getUUID());
            deadlines.remove(target.getUUID());
            interruptions.remove(target.getUUID());
            blockedUntil.put(target.getUUID(), body.level().getGameTime() + RETRY_TICKS);
        }
        if (leaning != 0) body.controls().release(Controls.Key.FORWARD);
        leaning = closeTicks = 0;
        target = null;
    }

    @Override public void stop(NumenPlayer body, StopReason why) {
        boolean repeated = target != null && why == StopReason.PREEMPTED
                && interruptions.merge(target.getUUID(), 1, Integer::sum) >= 2;
        clear(body, repeated);
    }

    @Override public String name() {
        return "strata.needs.pickup";
    }
}
