package com.strata.api;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.api.sdk.Example;
import com.dwinovo.numen.api.sdk.Fn;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.strata.survival.SurvivalPlans;
import com.strata.survival.SurvivalStage;

import java.util.Locale;

/** Lua-facing milestone state for the survival vertical slice. */
public final class StrataSurvivalApi {

    private StrataSurvivalApi() {}

    public record State(String stage, int deaths, String lastDeath, boolean recovering) {}

    @Fn("Start or resume Strata's survival milestone state for this body.")
    @Example("strata.survival.begin()")
    public static State begin(ServerCall call) {
        return state(SurvivalPlans.start(call.her()));
    }

    public record Mark(@Doc("Milestone name: collect, craft, navigate, combat, retreat or complete.") String stage) {}

    @Fn("Record the next survival milestone after a native Numen action completes.")
    @Example("strata.survival.mark(\"craft\")")
    public static State mark(ServerCall call, Mark args) {
        String value = args.stage().trim().toUpperCase(Locale.ROOT);
        SurvivalStage stage;
        try {
            stage = SurvivalStage.valueOf(value);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("unknown survival milestone " + args.stage());
        }
        if (stage == SurvivalStage.IDLE || stage == SurvivalStage.DEATH_RECOVERY) {
            throw new IllegalArgumentException("milestone is managed by the survival lifecycle: " + args.stage());
        }
        return state(SurvivalPlans.mark(call.her(), stage));
    }

    @Fn("Read the durable survival milestone and death-recovery state.")
    @Example("strata.survival.status()")
    public static State status(ServerCall call) {
        SurvivalPlans.Snapshot current = SurvivalPlans.current(call.her().getUUID());
        return current == null ? new State(SurvivalStage.IDLE.name(), 0, "", false) : state(current);
    }

    private static State state(SurvivalPlans.Snapshot snapshot) {
        return new State(snapshot.stage().name(), snapshot.deaths(),
                snapshot.lastDeath() == null ? "" : snapshot.lastDeath().toShortString(), snapshot.recovering());
    }
}
