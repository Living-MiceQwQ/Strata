package com.strata.pickup;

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
import com.dwinovo.numen.pathing.spec.RouteSpec;
import com.dwinovo.numen.task.move.Arrival;
import com.dwinovo.numen.task.move.Destination;
import com.dwinovo.numen.task.move.MoveToTaskRecord;
import com.dwinovo.numen.task.move.Where;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.item.ItemEntity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** One bounded, walk-only detour at a time. The original Numen task stays in its own slot. */
public final class PickupSweep implements Task {
    private static final RouteSpec WALK_ONLY = RouteSpec.defaults().edit().changes(false).consent(false).build();
    private static final int SCAN_INTERVAL = 5;
    private static final int RETRY_TICKS = 200;
    private final Map<UUID, Long> blockedUntil = new HashMap<>();
    private final PickupSources.Batch batch;
    private ItemEntity target;
    private BlockPos planned;
    private Trip route;
    private long nextScan;
    private long deadline;
    private int leaning;
    private int closeTicks;

    public PickupSweep(PickupSources.Batch batch) {
        this.batch = batch;
    }

    public static PickupSweep of(NumenPlayer body) {
        return body.state(PickupSweep.class, () -> new PickupSweep(null));
    }

    private static boolean canDetour(NumenPlayer body) {
        var record = CompanionTickDispatcher.currentTaskFor(body.getUUID());
        if (record == null) return true;
        if (record instanceof MoveToTaskRecord walk) {
            return walk.travel == Travel.WALK && !(walk.arrival.to() instanceof Where.Mob);
        }
        // The previous hunt has ended and the next one has not started.
        return "strata.vex.attack".equals(record.getToolName()) && record.getStartedGameTime() < 0;
    }

    @Override public boolean canRun(NumenPlayer body) {
        if (!body.isAlive() || body.isSpectator() || body.isPassenger() || body.isSleeping()
                || PlannedWater.active(body) || body.isUnderWater() || body.isInLava() || body.isOnFire() || body.isFallFlying()
                || body.containerMenu != body.inventoryMenu || body.isUsingItem()
                || batch == null && !canDetour(body)) return false;
        long now = body.level().getGameTime();
        if (target != null && valid(body, target) && now < deadline) return true;
        if (target != null) clear(body, !target.isRemoved() && now >= deadline);
        if (!body.onGround() && !body.isInWater() || now < nextScan) return false;

        // Check freshly generated loot before a sequence of hunts moves on.
        if (batch == null) nextScan = now + SCAN_INTERVAL;
        blockedUntil.values().removeIf(until -> until <= now);
        var needs = PickupNeeds.of(body);
        if (batch == null) {
            for (var item : body.level().getEntitiesOfClass(ItemEntity.class,
                    body.getBoundingBox().inflate(PickupOrigin.RADIUS))) {
                consider(body, needs, item);
            }
        }
        for (UUID id : PickupSources.owned(body)) {
            if (body.level().getEntity(id) instanceof ItemEntity item) consider(body, needs, item);
        }
        if (target == null) return false;
        deadline = now + Math.min(400, 60 + (int) Math.ceil(body.distanceTo(target) * 10));
        return true;
    }

    private void consider(NumenPlayer body, PickupList needs, ItemEntity item) {
        if (item == target || blockedUntil.containsKey(item.getUUID()) || !valid(body, item)) return;
        if (target == null || needs.rule(item.getItem().getItem()).prefer(body.distanceToSqr(item),
                needs.rule(target.getItem().getItem()), body.distanceToSqr(target))) {
            target = item;
        }
    }

    private boolean valid(NumenPlayer body, ItemEntity item) {
        PickupReceipt receipt = (PickupReceipt) item;
        if (item.level() != body.level() || !item.isAlive() || !receipt.strata$availableTo(body)
                || item.isInLava() || item.isOnFire() || item.getItem().isEmpty()
                || item.getInBlockState().is(BlockTags.FIRE)) return false;
        if (batch != null && batch != receipt.strata$batch()) return false;
        var inv = body.getInventory();
        return receipt.strata$origin().pursue(body.getUUID(), body.distanceToSqr(item),
                PickupNeeds.of(body).wants(item.getItem(), inv.getNonEquipmentItems()), batch != null)
                && (inv.getFreeSlot() >= 0 || inv.getSlotWithRemainingSpace(item.getItem()) >= 0);
    }

    @Override public TaskState tick(NumenPlayer body) {
        if (target == null || !valid(body, target)) {
            clear(body, false);
            return TaskState.RUNNING;
        }
        if (PickupGoal.inRange(body.getBoundingBox(), target.getBoundingBox())) {
            stopRoute();
            body.controls().stop();
            // Arrival alone is not a pickup. Wait for vanilla playerTouch (and Numen's receipt).
            if (!target.hasPickUpDelay() && ++closeTicks > 4) clear(body, true);
            return TaskState.RUNNING;
        }
        closeTicks = 0;
        if (route == null || !target.blockPosition().equals(planned)) {
            stopRoute();
            try {
                var arrival = Arrival.to(new Where.Mob(EntityRef.of(target)), null);
                var destination = Destination.of(body, arrival, Feet.cell(body));
                var goal = new PickupGoal(destination.goal(), target.getBoundingBox(), LongSet.of());
                planned = target.blockPosition();
                route = Trip.to(body, goal, WALK_ONLY, planned);
                leaning = 0;
            } catch (ApiError | IllegalArgumentException lost) {
                clear(body, true);
                return TaskState.RUNNING;
            }
        }
        switch (route.tick()) {
            case FAILED -> clear(body, true);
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
        if (route != null) route.stop();
        route = null;
    }

    private void clear(NumenPlayer body, boolean blocked) {
        stopRoute();
        if (target != null && blocked) {
            blockedUntil.put(target.getUUID(), body.level().getGameTime() + RETRY_TICKS);
        }
        if (leaning != 0) body.controls().release(Controls.Key.FORWARD);
        leaning = closeTicks = 0;
        target = null;
    }

    @Override public void stop(NumenPlayer body, StopReason why) {
        clear(body, false);
    }

    @Override public String name() {
        return "strata.needs.pickup";
    }
}
