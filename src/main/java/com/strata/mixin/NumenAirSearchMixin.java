package com.strata.mixin;

import com.dwinovo.numen.pathing.plan.Breath;
import com.dwinovo.numen.pathing.plan.Edit;
import com.dwinovo.numen.pathing.plan.Maneuver;
import com.dwinovo.numen.pathing.search.Search;
import com.dwinovo.numen.pathing.world.BodyStats;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.strata.navigation.WaterTravel;
import com.strata.navigation.ThreatField;
import com.dwinovo.numen.pathing.plan.WorldView;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.core.BlockPos;
import java.util.List;
import com.strata.navigation.WalkResources;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(targets = "com.dwinovo.numen.pathing.search.AStar", remap = false)
abstract class NumenAirSearchMixin {
    @Shadow @Final private Search search;
    @Shadow @Final private BodyStats body;
    @Unique private ThreatField strata$risk;
    @Unique private double[] strata$eta;
    @Unique private double strata$arrival;
    @Unique private WorldView strata$view;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void strata$init(CallbackInfo ci) {
        strata$risk = ThreatField.MODELS.get(search.model());
        if (strata$risk != null)
            strata$eta = new double[1024];
    }

    // Both the fast HOLDS path and verified lazy candidates enter relax. Unverified
    // guesses retain their optimistic lower bound until the real move is known.
    @WrapOperation(method = "relax",
            at = @At(value = "INVOKE",
                    target = "Lcom/dwinovo/numen/pathing/search/TripMemory$Frozen;blocks(Lcom/dwinovo/numen/pathing/"
                             + "plan/MoveKind;JJ)Z"))
    private boolean strata$skipBlocked(com.dwinovo.numen.pathing.search.TripMemory.Frozen memory,
            com.dwinovo.numen.pathing.plan.MoveKind kind, long from, long to, Operation<Boolean> original) {
        return original.call(memory, kind, from, to)
                || strata$risk != null && !strata$risk.blocked().isEmpty()
                && strata$risk.blocked().contains(new ThreatField.Transition(from, to));
    }

    @Unique private boolean strata$cacheable;
    @Unique private final java.util.Map<Long, Double> strata$cache = new java.util.HashMap<>();

    @Inject(method = "expand", at = @At("HEAD"))
    private void strata$from(
            CallbackInfo ci, @Local(argsOnly = true) WorldView here, @Local(argsOnly = true) List<Edit> done) {
        strata$cacheable = done.isEmpty();
        strata$view = here;
    }

    @ModifyExpressionValue(method = "verify",
            at = @At(value = "INVOKE",
                    target = "Lcom/dwinovo/numen/pathing/search/AStar;faced(Ljava/util/List;)Lcom/dwinovo/numen/"
                            + "pathing/plan/WorldView;"))
    private WorldView strata$verified(WorldView here) {
        strata$view = here;
        strata$cacheable = false;
        return here;
    }

    @ModifyArg(method = "relax",
            at = @At(value = "INVOKE", target = "Lcom/dwinovo/numen/pathing/search/OpenSet;pushOrUpdate(ID)V"),
            index = 0)
    private int strata$remember(int next) {
        if (strata$eta != null) {
            if (next >= strata$eta.length)
                strata$eta = java.util.Arrays.copyOf(strata$eta, next * 2);
            strata$eta[next] = strata$arrival;
        }
        return next;
    }

    // One AStar belongs to one search. The next priced edge consumes the wait.
    @Unique private int strata$wait;

    @ModifyVariable(method = "relax", at = @At("HEAD"), argsOnly = true, ordinal = 6)
    private int strata$spendStock(int alterations, @Local(argsOnly = true) Maneuver step) {
        if (alterations == 0 || step == null || !WalkResources.limitsStock(search.model().spec()))
            return alterations;
        int placed = 0;
        for (Edit edit : step.edits())
            if (edit instanceof Edit.Place)
                placed++;
        return placed;
    }

    @WrapOperation(method = "relax",
            at = @At(value = "INVOKE",
                    target = "Lcom/dwinovo/numen/pathing/plan/Breath;after(Lcom/dwinovo/numen/pathing/plan/"
                            + "Breath$Air;ZD)Lcom/dwinovo/numen/pathing/plan/Breath$Air;"))
    private Breath.Air strata$refill(Breath breath, Breath.Air before, boolean submerged, double ticks, Operation<Breath.Air> after,
            @Local(argsOnly = true) Maneuver step) {
        strata$wait = 0;
        if (submerged && step != null && !breath.rested(before)
                && WaterTravel.airAtStart(search.view(), step, body.eyeHeight())) {
            strata$wait = WaterTravel.waitTicks(breath, before, true);
            if (strata$wait > 0)
                before = breath.after(before, false, strata$wait);
        }
        Breath.Air result = after.call(breath, before, submerged, ticks);
        if (!breath.lasts(result))
            strata$wait = 0;
        return result;
    }

    @ModifyExpressionValue(method = "relax",
            at = @At(value = "INVOKE", target = "Lcom/dwinovo/numen/pathing/search/Favoring;factor(J)D"))
    private double strata$chargeRefill(double factor, @Local(argsOnly = true, ordinal = 0) double cost,
            @Local(argsOnly = true, ordinal = 1) double ticks, @Local(argsOnly = true, ordinal = 0) int from,
            @Local(argsOnly = true, ordinal = 3) int x, @Local(argsOnly = true, ordinal = 4) int y,
            @Local(argsOnly = true, ordinal = 5) int z, @Local(argsOnly = true) Maneuver step) {
        int wait = strata$wait;
        strata$wait = 0;
        if (strata$risk == null)
            return factor + wait / cost;
        double eta = strata$arrival = strata$eta[from] + ticks + wait;
        var pos = new BlockPos(x, y, z);
        double danger = 0;
        if (eta <= 120 && !strata$risk.sources().isEmpty()) {
            var edits = step == null ? List.<Edit>of() : step.edits();
            boolean cache = strata$cacheable && edits.isEmpty() && strata$cache.size() < 8192;
            long key = pos.asLong() * 131 + (long) (eta <= 20 ? eta : eta <= 60 ? 20 + eta / 4 : 40 + eta / 10);
            Double saved = cache ? strata$cache.get(key) : null;
            danger = saved == null ? strata$risk.danger(strata$view, x + 0.5, y, z + 0.5, eta, edits) : saved;
            if (cache && saved == null)
                strata$cache.put(key, danger);
        }
        if (step != null && !step.edits().isEmpty()) {
            var p = step.from();
            danger += strata$risk.danger(
                              strata$view, p.getX() + 0.5, p.getY(), p.getZ() + 0.5, strata$eta[from], List.of())
                    * ticks / 20;
        }
        double extra = danger * (strata$risk.urgent() ? 45 : 90) / strata$risk.hp();
        if (strata$risk.avoid().contains(pos.asLong()))
            extra += 10000;
        if (eta <= 120) extra += ThreatField.edgeCost(strata$view, pos);
        double dark = strata$risk.darkness(strata$view, pos, eta);
        if (eta <= 120 && step != null && !step.edits().isEmpty() && (!strata$risk.sources().isEmpty() || dark > 0
                || strata$risk.darkness(strata$view, step.from(), eta) > 0)
                && step.edits().stream().anyMatch(Edit.Place.class::isInstance)
                && strata$risk.bridge(search.view(), step.from(), pos)) {
            // Discount construction time only. Never discount exposure, oxygen or lethal terrain.
            factor -= Math.min(Math.max(0, factor - 0.75), 6.0 / cost);
        }
        return factor + (wait + extra + dark) / cost;
    }
}
