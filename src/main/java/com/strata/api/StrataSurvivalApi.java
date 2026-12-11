package com.strata.api;

import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.api.sdk.Fn;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.strata.survival.SurvivalPlans;
import com.strata.survival.SurvivalStage;

import java.util.Locale;

/** Records milestones during the optional survival workflow. */
public final class StrataSurvivalApi {

    private StrataSurvivalApi() {}

    public record Mark(@Doc("Workflow milestone.") String stage) {}

    @Fn("Record a completed survival milestone.")
    public static void mark(ServerCall call, Mark args) {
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
        SurvivalPlans.mark(call.her(), stage);
    }
}
