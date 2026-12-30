package com.strata.navigation;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.pathing.api.Navigation;
import com.google.common.collect.MapMaker;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** A task may replace its Trip after a reflex. Keep the history outside Trip. */
public final class JourneyGuard {
    private static final Map<Object, Map<BlockPos, JourneyGuard>> TASKS = new MapMaker().weakKeys().makeMap();
    public static JourneyGuard forTask(Object task, BlockPos destination) {
        return TASKS.computeIfAbsent(task, k -> new HashMap<>()).computeIfAbsent(destination, k -> new JourneyGuard());
    }
    public final Set<ThreatField.Transition> blocked = new HashSet<>();
    public final Set<Long> avoid = new HashSet<>();
    private final SurvivalPolicy.Progress progress = new SurvivalPolicy.Progress();
    private record Edge(long from, long to, boolean oxygen) {}
    private final Map<Edge, Integer> failures = new HashMap<>();
    private static final ThreadLocal<JourneyGuard> ACTIVE = new ThreadLocal<>();
    private Edge pending;

    public <T> T observing(java.util.function.Supplier<T> operation) {
        JourneyGuard previous = ACTIVE.get();
        ACTIVE.set(this);
        try {
            return operation.get();
        } finally {
            if (previous == null)
                ACTIVE.remove();
            else
                ACTIVE.set(previous);
        }
    }

    public static void failed(
            com.dwinovo.numen.pathing.plan.Maneuver move, com.dwinovo.numen.pathing.drive.Blockage blockage) {
        JourneyGuard guard = ACTIVE.get();
        if (guard == null)
            return;
        var edge = new Edge(move.from().asLong(), move.to().asLong(),
                blockage.reason() == com.dwinovo.numen.pathing.plan.Reason.OUT_OF_BREATH);
        int count = guard.failures.merge(edge, 1, Integer::sum);
        if (count >= 2) {
            guard.pending = edge;
            com.strata.StrataMod.LOG.info(
                    "[strata-route] edge={} to={} oxygen={} failures={}", move.from(), move.to(), edge.oxygen, count);
        }
    }
    private final Set<Long> edited = new HashSet<>();
    private final Set<Long> reached = new HashSet<>();
    private BlockPos plannedStep;
    private int advance;
    private long next, expires, nextDarkReview;
    private long lastEdge;
    private int refused, returns;
    private java.lang.ref.WeakReference<Navigation> last = new java.lang.ref.WeakReference<>(null);
    private boolean rerouted;
    private double lastHealth;
    private long gearMark = -1;
    private boolean lostTool;
    private long missingAt = Long.MIN_VALUE;
    private boolean lowAir;
    private int waypoints;
    private double closest = Double.POSITIVE_INFINITY;

    public String check(NumenPlayer body, Navigation nav, BlockPos target, boolean urgent,
            List<net.minecraft.world.item.Item> materials) {
        long now = body.level().getGameTime();
        if (now >= expires) {
            avoid.clear();
            blocked.clear();
        }
        if (last.get() != nav) {
            last = new java.lang.ref.WeakReference<>(nav);
            next = 0;
            lastEdge = 0;
        }
        if (target != null) {
            double distance = body.position().distanceTo(Vec3.atBottomCenterOf(target));
            if (distance < closest - 0.5) {
                closest = distance;
            }
            if (plannedStep != null && plannedStep.distToCenterSqr(body.position()) < 1.5
                    && reached.add(plannedStep.asLong())) {
                waypoints++;
                advance++;
            }
            int state = progress.advance(distance, advance);
            if (state != 0)
                com.strata.StrataMod.LOG.info("[strata-route] stalled={} target={} edits={} waypoints={} closest={} distance={}",
                        state == 1 ? SurvivalPolicy.REROUTE : SurvivalPolicy.STOP, target, edited.size(), waypoints, closest, distance);
            if (state == 2)
                return "route_loop: no useful progress after rerouting for 800 active ticks";
            if (state == 1) {
                rerouted = true;
                return replan(now, lastEdge);
            }
        }
        if (pending != null) {
            var edge = pending;
            pending = null;
            if (failures.get(edge) >= 3 || rerouted)
                return (edge.oxygen ? "insufficient_air" : "movement_blocked") + ": repeated failed edge "
                        + BlockPos.of(edge.from) + " to " + BlockPos.of(edge.to);
            blocked.add(new ThreatField.Transition(edge.from, edge.to));
            return replan(now, edge.to);
        }
        long mark = body.brokenGearMark();
        if (gearMark >= 0 && gearMark != mark && !urgent) {
            lostTool |= body.brokenGearSince(gearMark).stream().anyMatch(b ->
                    b.item().getDefaultInstance().has(net.minecraft.core.component.DataComponents.TOOL));
        }
        gearMark = mark;
        if (!lostTool && now < next && body.getHealth() >= lastHealth)
            return null;
        lastHealth = body.getHealth();
        var route = nav.remaining();
        if (route.isEmpty())
            return null;
        var first = route.getFirst().maneuver();
        if (!urgent && first.submerged()) {
            var breath = com.dwinovo.numen.pathing.api.Snapshots.breath(body);
            var air = breath.now();
            for (var leg : route) {
                if (!leg.maneuver().submerged()) break;
                air = breath.after(air,true,leg.ticks());
            }
            // Observe the current dive. Air recovery and course changes stay with Numen.
            if (!breath.lasts(air) && !lowAir)
                com.strata.StrataMod.LOG.info("[strata-route] body={} air={} projected={} tick={}",
                        body.getUUID(),breath.now().left(),air.left(),now);
            lowAir = !breath.lasts(air);
        } else lowAir = false;
        if (!urgent && !first.submerged() && !body.isInWater()
                && first.edits().stream().anyMatch(com.dwinovo.numen.pathing.plan.Edit.Place.class::isInstance)
                && first.edits().stream().noneMatch(com.dwinovo.numen.pathing.plan.Edit.Dig.class::isInstance)
                && com.dwinovo.numen.nav.ThrowawayBlocks.next(body,materials).isEmpty()) {
            if (missingAt == first.to().asLong())
                return "no_material: " + com.dwinovo.numen.nav.ThrowawayBlocks.shortageAdvice(body,materials);
            missingAt = first.to().asLong();
            return replan(now,missingAt);
        }
        if (missingAt != Long.MIN_VALUE && com.dwinovo.numen.nav.ThrowawayBlocks.next(body,materials).isPresent())
            missingAt = Long.MIN_VALUE;
        if (lostTool) {
            lostTool = false;
            for (var leg : route) {
                for (var edit : leg.maneuver().edits()) {
                    if (edit instanceof com.dwinovo.numen.pathing.plan.Edit.Dig dig
                            && dig.state().requiresCorrectToolForDrops() && ClearanceTools.matchingSlot(body,dig.state()) < 0) {
                        com.strata.StrataMod.LOG.info("[strata-route] tool lost, repricing at {} need={}",
                                dig.pos(),ClearanceTools.requiredTool(dig.state()));
                        ClearanceTools.report(body,dig.pos(),dig.state());
                        return replan(now,leg.maneuver().to().asLong());
                    }
                }
            }
        }
        if (!urgent) {
            var rejected = ReturnRisk.of(body).unsafeStep(body,route);
            if (rejected != null) {
                if (++returns > 1) return "dangerous_route: repeated retreat from " + rejected.toShortString();
                return replan(now,rejected.asLong());
            }
        }
        next = now + SurvivalPolicy.RETRY;
        var report = nav.report();
        for (var entry : report.ledger().entries()) {
            if (entry instanceof com.dwinovo.numen.pathing.drive.EditLedger.Dug dig)
                if (edited.add(dig.pos().asLong()) && dig.pos().distSqr(route.getFirst().maneuver().to()) < 9) advance++;
            if (entry instanceof com.dwinovo.numen.pathing.drive.EditLedger.Placed place)
                if (edited.add(place.pos().asLong()) && place.pos().distSqr(route.getFirst().maneuver().to()) < 9) advance++;
        }
        plannedStep = route.getFirst().maneuver().to();
        lastEdge = plannedStep.asLong();
        ThreatField field = ThreatField.sample(body);
        if (!urgent && now >= nextDarkReview && SurvivalPolicy.night(field.clock())) {
            nextDarkReview = now + 100;
            long dark = route.stream().limit(10).filter(leg ->
                    field.darkness(body.level(),leg.maneuver().to(),20)>0).count();
            if (dark >= 6 && route.size()>10 && !field.sources().isEmpty()) {
                com.strata.StrataMod.LOG.info("[strata-risk] night recheck dark={} threats={}", dark,field.sources().size());
                return replan(now, 0);
            }
        }
        if (field.sources().isEmpty())
            return null;
        double time = 0, exposure = 0;
        List<com.dwinovo.numen.pathing.plan.Edit> edits = new ArrayList<>();
        for (var leg : route) {
            var m = leg.maneuver();
            BlockPos pos = m.to();
            if (!body.level().hasChunkAt(pos) || time > 60)
                break;
            double before = field.danger(
                    body.level(), m.from().getX() + 0.5, m.from().getY(), m.from().getZ() + 0.5, time, edits);
            time += leg.ticks();
            edits.addAll(m.edits());
            double after = field.danger(body.level(), pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, time, edits);
            exposure += Math.max(before, after) * leg.ticks() / 20;
            boolean saferStep = after < before;
            boolean unsafeEdit = !m.edits().isEmpty() && before * leg.ticks() / 20 >= field.hp()
                    && !(urgent && saferStep);
            String shooter = urgent ? null : field.reentry(body.level(), m.from(), pos, time, edits);
            if (shooter != null || unsafeEdit || SurvivalPolicy.reject(Math.max(after, exposure), field.hp(), urgent)) {
                if (urgent || ++refused >= 3)
                    return "dangerous_route: "
                            + (shooter == null ? "mob exposure" : "returning into fire from " + shooter) + " at "
                            + pos.toShortString() + " ETA=" + Math.round(time) + " ticks, expected damage="
                            + Math.round(Math.max(after, exposure)) + ", effective HP=" + Math.round(field.hp());
                return replan(now, pos.asLong());
            }
        }
        refused = 0;
        return null;
    }
    private String replan(long now, long edge) {
        if (edge != 0)
            avoid.add(edge);
        expires = now + 200;
        return "replan";
    }
}
