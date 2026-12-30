package com.strata.api;

import com.dwinovo.numen.api.sdk.ApiFunction;
import com.dwinovo.numen.api.sdk.Binder;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.api.sdk.EntityRef;
import com.dwinovo.numen.api.sdk.Example;
import com.dwinovo.numen.api.sdk.Fn;
import com.dwinovo.numen.api.sdk.Job;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import com.strata.tactics.TacticalSettings;
import com.strata.tactics.VexOrder;
import com.strata.tactics.VexOrderRecord;
import com.strata.tactics.VexOrderTask.Outcome;
import com.strata.tactics.VexTargeting;
import com.strata.task.StrataTasks;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;

import java.util.ArrayList;
import java.util.List;

/** Objectives the Numen agent can dispatch through Vex's original controllers. */
public final class StrataVexApi {

    private StrataVexApi() {}

    public static List<ApiFunction> functions() {
        var functions = new ArrayList<>(Binder.bind("strata", "vex", StrataVexApi.class));
        functions.addAll(VexTaskEntries.functions());
        return List.copyOf(functions);
    }

    public record Attack(@Doc("A living entity or End crystal from numen.scan.entities.") EntityRef target) {}

    @Fn("Fight the selected target. One dragon order persists through flight and perching. "
            + "Target an End crystal separately to destroy it.")
    @Example("strata.vex.attack(numen.scan.entities('hostile')[1])")
    public static Job<Outcome> attack(ServerCall call, Attack args) {
        Entity target = call.entity(args.target());
        if (!(target instanceof LivingEntity || target instanceof EndCrystal) || !target.isAlive()) {
            throw new ApiError(ErrorKind.NOT_FOUND, "Expected a live entity or End crystal", null);
        }
        var blocked = attackBlock(call.her(), target);
        if (blocked != null) throw blocked;
        return order(call, new VexOrder.Attack(target, target.getName().getString()), 2_400);
    }

    static ApiError attackBlock(com.dwinovo.numen.api.entity.NumenPlayer body, Entity target) {
        if (!TacticalSettings.enabled())
            return new ApiError(ErrorKind.DENIED, "Vex execution is disabled on this server", null);
        if (target instanceof LivingEntity living && !VexTargeting.admits(body, living, true))
            return new ApiError(ErrorKind.DENIED, VexTargeting.denial(body, living), null);
        var verdict = com.dwinovo.numen.api.permission.Permission.judge(body,
                com.dwinovo.numen.api.permission.Action.attack(target));
        if (!verdict.allowed())
            return new ApiError(verdict.kind() == com.dwinovo.numen.permission.Verdict.Kind.ASK
                    ? ErrorKind.NEEDS_CONSENT : ErrorKind.DENIED, verdict.reason(), null);
        return null;
    }

    static Job<Outcome> order(ServerCall call, VexOrder order, int budget) {
        if (!TacticalSettings.enabled()) {
            throw new ApiError(ErrorKind.DENIED, "Vex execution is disabled on this server", null);
        }
        VexOrderRecord record = new VexOrderRecord(call, order, budget);
        StrataTasks.track(call.her(), record);
        return Job.of(record);
    }

    static ApiError badArgument(String message) {
        return new ApiError(ErrorKind.BAD_ARGUMENT, message, null);
    }
}
