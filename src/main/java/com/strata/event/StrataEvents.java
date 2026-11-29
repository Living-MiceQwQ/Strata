package com.strata.event;

import com.dwinovo.numen.api.CompanionEvent;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.StrataMod;
import com.strata.body.NumenBodies;
import com.strata.probe.ProbeTaskRecord;
import com.strata.task.StrataTasks;

import net.minecraft.core.BlockPos;

/**
 * Strata's read-only view of the companion lifecycle.
 *
 * <p>Phase 1 uses these callbacks for two things: writing the compatibility evidence
 * into the log, and dispatching one deterministic probe task when a body enters the
 * world. Handlers run on the server main thread inside Numen's event dispatch, so they
 * must be quick and never call into the task slot beyond what Numen allows here.
 */
public final class StrataEvents {

    private StrataEvents() {}

    public static void onSpawn(NumenPlayer body) {
        NumenBodies.remember(body);
        StrataMod.LOG.info("[strata] companion_spawn name={} uuid={} owner={} at={}",
                body.getName().getString(), body.getUUID(), body.ownerName(), body.blockPosition().toShortString());

        // One small walk per fresh body. The spawn event also fires after a death and
        // respawn, which is why the target is derived from the body's current position
        // rather than from a stored one.
        BlockPos target = body.blockPosition().offset(3, 0, 0);
        long deadline = body.level().getGameTime() + ProbeTaskRecord.DEADLINE_TICKS;
        StrataTasks.dispatch(body, new ProbeTaskRecord(ProbeTaskRecord.TOOL_NAME, deadline, target));
        StrataMod.LOG.info("[strata] probe task dispatched target={}", target.toShortString());
    }

    public static void onRemove(NumenPlayer body) {
        NumenBodies.forget(body);
        StrataTasks.clear(body.getUUID());
        StrataMod.LOG.info("[strata] companion_remove name={} uuid={}", body.getName().getString(), body.getUUID());
    }

    public static void onDeath(NumenPlayer body) {
        // A death event can arrive before REMOVE. Clear the Strata-side task slot here so
        // an operator cannot later cancel a task whose body has already died.
        StrataTasks.clear(body.getUUID());
        StrataMod.LOG.info("[strata] companion_death name={} uuid={}", body.getName().getString(), body.getUUID());
    }

    public static void onTaskFinished(CompanionEvent.TaskFinished finished) {
        StrataTasks.finished(finished.companion().getUUID(), finished.taskId());
        StrataMod.LOG.info("[strata] task_finished id={} task={} status={} result={}",
                finished.taskId(), finished.task(), finished.status(), finished.result());
    }

    public static void onRunStarted(CompanionEvent.RunStarted started) {
        StrataMod.LOG.info("[strata] run_started id={}", started.runId());
    }

    public static void onRunEnded(CompanionEvent.RunEnded ended) {
        StrataMod.LOG.info("[strata] run_ended id={} outcome={} reason={}",
                ended.runId(), ended.outcome(), ended.reason());
    }
}
