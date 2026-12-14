package com.strata.navigation;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.pathing.api.Outcome;
import com.dwinovo.numen.pathing.api.Snapshots;
import com.dwinovo.numen.pathing.search.Route;
import com.google.common.collect.MapMaker;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Split an otherwise breathless swim into ordinary air-limited trips. */
public final class SwimStop {
    private static final Map<Outcome.Breathless, Route> ROUTES = new MapMaker().weakKeys().makeMap();
    private final DoorSupport door;
    private final BlockPos lower;
    private boolean recovering;
    private int ticks;

    public SwimStop(BlockPos lower) {
        this.lower = lower;
        door = new DoorSupport(lower);
    }

    public static void remember(Outcome.Breathless dive, Route route) {
        ROUTES.put(dive, route);
    }

    // Farthest reachable stop minimizes the number of door cycles on this corridor.
    static int firstStop(int initial, int refill, int end, List<Integer> sites) {
        int first = -1;
        int reach = initial;
        int index = 0;
        while (reach < end) {
            int before = index;
            while (index < sites.size() && sites.get(index) <= reach) index++;
            if (before == index) return -1;
            int stop = sites.get(index - 1);
            if (first < 0) first = stop;
            reach = stop + refill;
        }
        return first;
    }

    public static BlockPos plan(NumenPlayer body, Outcome.Breathless dive, Set<BlockPos> used) {
        Route route = ROUTES.remove(dive);
        if (route == null) return null;
        var sites = new LinkedHashMap<Integer, BlockPos>();
        var breath = Snapshots.breath(body);
        int initial = (int) breath.spare(breath.now()) - 12;
        int refill = (int) breath.spare(breath.after(breath.now(), false, breath.maxSupply())) - 32;
        boolean started = false;
        double elapsed = 0;
        for (var leg : route.legs()) {
            var step = leg.maneuver();
            if (!started && step.from().equals(dive.from())) {
                started = true;
                if (WaterTravel.airAtStart(body.level(), step, body.getEyeHeight())) initial = refill;
            }
            if (!started) continue;
            elapsed += leg.ticks();
            BlockPos p = step.to();
            if (p.equals(dive.to())) break;
            if (!used.contains(p) && body.level().hasChunkAt(p)
                    && body.level().getFluidState(p).is(FluidTags.WATER)
                    && DoorSupport.site(body, p)
                    && (!DoorSupport.hasDoor(body) || DoorSupport.canPlace(body, p))) {
                sites.put((int) Math.ceil(elapsed), p);
            }
        }
        return sites.get(firstStop(initial, refill, (int) Math.ceil(elapsed), List.copyOf(sites.keySet())));
    }

    // The driver may drop plannedDive while braking at the final door cell.
    public void approaching(NumenPlayer body) {
        if (body.position().distanceToSqr(Vec3.atBottomCenterOf(lower)) <= 2.25
                && DoorSupport.canPlace(body, lower)) PlannedWater.reserve(body, 24);
    }

    public DoorSupport.Result tick(NumenPlayer body) {
        body.controls().releaseAll();
        if (++ticks > 400) return DoorSupport.Result.FAILED;
        PlannedWater.reserve(body, 12);
        if (recovering) return door.recover(body);
        if (!door.intact(body)) {
            Vec3 feet = Vec3.atBottomCenterOf(lower);
            if (body.position().distanceTo(feet) > 0.13) {
                BreathRescue.steer(body, body.position(), feet, 0.07);
                return DoorSupport.Result.RUNNING;
            }
            return door.place(body) == DoorSupport.Result.FAILED
                    ? DoorSupport.Result.FAILED : DoorSupport.Result.RUNNING;
        }
        if (body.isEyeInFluid(FluidTags.WATER)) {
            BreathRescue.steer(body, body.position(), DoorSupport.inside(body.level(), lower), 0.03);
        } else if (body.getAirSupply() >= body.getMaxAirSupply()) {
            recovering = true;
        }
        return DoorSupport.Result.RUNNING;
    }
}
