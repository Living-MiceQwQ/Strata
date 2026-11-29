package com.strata.api;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.api.sdk.Example;
import com.dwinovo.numen.api.sdk.Fn;
import com.dwinovo.numen.api.sdk.Job;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.strata.probe.ProbeTaskRecord;
import com.strata.task.StrataTasks;

import net.minecraft.core.BlockPos;

/**
 * {@code strata.probe}: the Phase 1 Lua-facing capability group.
 *
 * <p>It exists to prove three things at once: the group is registered through the Numen
 * gate, the function signature is understood by Numen's API index, and a call dispatched
 * by the model becomes a Strata task on the companion body.
 */
public final class StrataProbeApi {

    private StrataProbeApi() {}

    /** How far east to walk, in blocks. */
    public record Walk(@Doc("How many blocks east to walk, 1 to 8.") int distance) {}

    @Fn("Walk a short straight line east. Used to prove the Strata task runner is wired to the companion body.")
    @Example("strata.probe.walk({distance = 3})")
    public static Job<Void> walk(ServerCall call, Walk args) {
        NumenPlayer her = call.her();
        int distance = Math.max(1, Math.min(8, args.distance()));
        BlockPos target = her.blockPosition().offset(distance, 0, 0);
        long deadline = her.level().getGameTime() + ProbeTaskRecord.DEADLINE_TICKS;
        ProbeTaskRecord record = new ProbeTaskRecord(ProbeTaskRecord.TOOL_NAME, deadline, target);
        // Job dispatch happens after this method returns. Track it now so the operator stop
        // command and lifecycle cleanup see Lua-created work as well as command-created work.
        StrataTasks.track(her, record);
        return Job.of(record);
    }
}
