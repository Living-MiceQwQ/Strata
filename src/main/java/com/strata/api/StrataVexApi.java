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
import net.minecraft.world.entity.LivingEntity;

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

    public record Attack(@Doc("A living entity from numen.scan.entities.") EntityRef target) {}

    @Fn("Fight a living entity.")
    @Example("strata.vex.attack(numen.scan.entities('hostile')[1])")
    public static Job<Outcome> attack(ServerCall call, Attack args) {
        if (!(call.entity(args.target()) instanceof LivingEntity target) || !target.isAlive()) {
            throw new ApiError(ErrorKind.NOT_FOUND, "The target is no longer a living entity", null);
        }
        if (!VexTargeting.admits(call.her(), target, true)) {
            throw new ApiError(ErrorKind.DENIED, "This target cannot be attacked", null);
        }
        return order(call, new VexOrder.Attack(target.getUUID(), target.getName().getString()), 2_400);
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
