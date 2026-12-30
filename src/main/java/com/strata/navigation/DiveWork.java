package com.strata.navigation;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.CompanionTickDispatcher;
import com.dwinovo.numen.pathing.api.Snapshots;
import com.dwinovo.numen.pathing.plan.ToolChoice;
import com.dwinovo.numen.pathing.search.*;
import com.dwinovo.numen.task.move.Where;
import com.dwinovo.numen.task.move.Arrival;
import com.strata.StrataMod;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Lifetime of the parent job, including nested movement errands. */
public final class DiveWork {
    private String task;
    private DoorSupport shelter;
    private int cycles, dug;
    private double exit;
    private boolean recovering;

    public static DiveWork of(NumenPlayer player) {
        var work = player.state(DiveWork.class, DiveWork::new);
        var current = CompanionTickDispatcher.currentTaskFor(player.getUUID());
        String id = current == null ? null : current.publicId();
        if (!Objects.equals(work.task, id)) {
            work.task = id;
            work.shelter = null;
            work.cycles = work.dug = 0;
            work.recovering = false;
        }
        return work;
    }
    public void surfaced() {
        cycles++;
    }
    public boolean stalled() {
        return cycles >= 2;
    }
    public void progress(int count) {
        if (count > dug) {
            cycles = 0;
            dug = count;
        }
    }
    public boolean recover(NumenPlayer body) {
        if (shelter == null)
            return false;
        if (!recovering
                && (!shelter.intact(body) || body.getAirSupply() < body.getMaxAirSupply()
                        || !SurvivalPolicy.dive(Snapshots.breath(body).now().left(), 0, 12, exit)))
            return false;
        recovering = true;
        if (shelter.recover(body) == DoorSupport.Result.RUNNING)
            return true;
        shelter = null;
        return false;
    }

    public static final class Plan {
        private BlockPos destination;
        private Pending<SearchResult> pending;
        private double out, work;
        private boolean checked;
        private int ticks;
        public String failure;
        public boolean waiting;
        public BlockPos site;
        public void cancel() {
            if (pending != null)
                pending.cancel();
            pending = null;
        }

        public void inspect(NumenPlayer body, Arrival arrival, List<Route.Leg> legs) {
            Where target = arrival.to();
            waiting = false;
            if (of(body).stalled()) {
                failure = "insufficient_air: two surfacing cycles without work";
                return;
            }
            if (checked || site != null)
                return;
            if (pending != null) {
                SearchResult answer = pending.poll();
                if (answer == null && ++ticks < 40) {
                    waiting = true;
                    return;
                }
                if (answer == null) {
                    cancel();
                    failure = "air return search incomplete";
                    return;
                }
                pending = null;
                double back = answer.arrived() && answer.route().edits().isEmpty()
                        ? answer.route().legs().stream().mapToDouble(Route.Leg::ticks).sum()
                        : Double.POSITIVE_INFINITY;
                double air = Snapshots.breath(body).now().left();
                StrataMod.LOG.info("[strata-dive] destination={} air={} out={} work={} back={}", destination, air, out,
                        work, back);
                if (SurvivalPolicy.dive(air, out, work, back)) {
                    checked = true;
                    return;
                }
                if (!Double.isFinite(back)) {
                    failure = "air return search did not verify a usable exit";
                    return;
                }
                for (BlockPos p : BlockPos.withinManhattan(destination, 1, 1, 1)) {
                    if (!body.level().hasChunkAt(p) || !body.level().getFluidState(p).is(FluidTags.WATER)
                            || !DoorSupport.site(body, p))
                        continue;
                    double detour = Math.sqrt(p.distSqr(destination)) * Snapshots.swimTicksPerBlock(body);
                    if (!SurvivalPolicy.dive(air, out + detour, 12, 0)
                            || !SurvivalPolicy.dive(Snapshots.breath(body).maxSupply(), detour, 12, back))
                        continue;
                    if (!p.equals(destination)
                            && !SurvivalPolicy.dive(Snapshots.breath(body).maxSupply(), detour, work, detour))
                        continue;
                    if (!DoorSupport.hasDoor(body)) {
                        if (!DoorSupport.allowed(body, p, Items.OAK_DOOR))
                            continue;
                        failure = "insufficient_air: bring 1 reusable door for this work site";
                        return;
                    }
                    if (!DoorSupport.canPlace(body, p))
                        continue;
                    site = p.immutable();
                    of(body).exit = back + detour;
                    return;
                }
                failure = "insufficient_air: no verified work and return route with one door";
                return;
            }
            if (legs.isEmpty() || !legs.getFirst().maneuver().submerged())
                return;
            destination = legs.getLast().maneuver().to();
            if (!body.level().hasChunkAt(destination)
                    || AirSearch.breathable(
                            body.level(), Vec3.atBottomCenterOf(destination).add(0, body.getEyeHeight(), 0)))
                return;
            BlockPos cell = switch (target) {
                case Where.Cell c -> c.pos();
                case Where.Cells cells ->
                    cells.items()
                            .stream()
                            .map(Where.Cell::pos)
                            .min(Comparator.comparingDouble(destination::distSqr))
                            .orElse(null);
                default -> null;
            };
            if (cell == null || cell.distSqr(destination) > 36 || !body.level().hasChunkAt(cell))
                return;
            out = 0;
            for (var leg : legs) {
                if (!leg.maneuver().submerged())
                    return;
                out += leg.ticks();
            }
            var snapshot = Snapshots.of(body).afoot();
            work = arrival.how() != Arrival.How.DIG
                    ? 12
                    : new ToolChoice(snapshot).handTicks(body.level().getBlockState(cell), true,
                              body.level().getBlockState(destination.below()).isSolidRender())
                            + 4;
            pending = Searches.submit(
                    AirSearch.route(WorldSnapshot.around(body.level(), destination, 2), destination, snapshot),
                    Searches.Urgency.NOW);
            waiting = true;
        }

        public DoorSupport.Result breathe(NumenPlayer body) {
            if (++ticks > 400)
                return DoorSupport.Result.FAILED;
            var state = of(body);
            if (state.shelter == null)
                state.shelter = new DoorSupport(site);
            body.controls().releaseAll();
            if (!state.shelter.intact(body)) {
                Vec3 feet = Vec3.atBottomCenterOf(site);
                if (body.position().distanceTo(feet) > 0.14) {
                    BreathRescue.steer(body, body.position(), feet, 0.07);
                    return DoorSupport.Result.RUNNING;
                }
                return state.shelter.place(body) == DoorSupport.Result.FAILED ? DoorSupport.Result.FAILED
                                                                              : DoorSupport.Result.RUNNING;
            }
            if (body.isEyeInFluid(FluidTags.WATER))
                BreathRescue.steer(body, body.position(), DoorSupport.inside(body.level(), site), 0.03);
            else if (body.getAirSupply() >= body.getMaxAirSupply()) {
                checked = true;
                site = null;
                return DoorSupport.Result.DONE;
            }
            return DoorSupport.Result.RUNNING;
        }
    }
}
