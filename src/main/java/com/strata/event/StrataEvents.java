package com.strata.event;

import com.dwinovo.numen.api.CompanionEvent;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.StrataMod;
import com.strata.body.NumenBodies;
import com.strata.probe.ProbeTaskRecord;
import com.strata.survival.SurvivalPlans;
import com.strata.tactics.VexDriver;
import com.strata.tactics.VexOrderTask;
import com.strata.task.StrataTasks;

import net.minecraft.core.BlockPos;

/**
 * Strata's read-only view of the companion lifecycle.
 *
 * <p>These callbacks record lifecycle evidence, maintain the survival recovery state and
 * dispatch one deterministic compatibility probe for an otherwise idle body. Handlers
 * run on the server main thread inside Numen's event dispatch, so they must be quick and
 * never call into the task slot beyond what Numen allows here.
 */
public final class StrataEvents {

    private StrataEvents() {}

    public static void onSpawn(NumenPlayer body) {
        NumenBodies.remember(body);
        SurvivalPlans.Snapshot recovery = SurvivalPlans.onSpawn(body);
        StrataMod.LOG.info("[strata] companion_spawn name={} uuid={} owner={} at={}",
                body.getName().getString(), body.getUUID(), body.ownerName(), body.blockPosition().toShortString());
        if (recovery.recovering()) {
            StrataMod.LOG.info("[strata-survival] death recovery resumed uuid={} deaths={} lastDeath={}",
                    body.getUUID(), recovery.deaths(), recovery.lastDeath());
        }

        boolean probeEnabled = Boolean.parseBoolean(System.getProperty("strata.spawn-probe.enabled", "true"));
        boolean survivalActive = recovery.stage() != com.strata.survival.SurvivalStage.IDLE
                && recovery.stage() != com.strata.survival.SurvivalStage.COMPLETE;
        if (probeEnabled && !survivalActive) {
            // One small walk per fresh body. A survival plan owns its first task chain,
            // so the compatibility probe must not move that body behind its back.
            BlockPos target = body.blockPosition().offset(3, 0, 0);
            long deadline = body.level().getGameTime() + ProbeTaskRecord.DEADLINE_TICKS;
            StrataTasks.dispatch(body, new ProbeTaskRecord(ProbeTaskRecord.TOOL_NAME, deadline, target));
            StrataMod.LOG.info("[strata] probe task dispatched target={}", target.toShortString());
        } else if (survivalActive) {
            StrataMod.LOG.info("[strata-survival] spawn probe skipped for active plan stage={}", recovery.stage());
        }
    }

    public static void onRemove(NumenPlayer body) {
        VexOrderTask.releaseBody(body);
        VexDriver.releaseBody(body);
        NumenBodies.forget(body);
        StrataTasks.clear(body.getUUID());
        StrataMod.LOG.info("[strata] companion_remove name={} uuid={}", body.getName().getString(), body.getUUID());
    }

    public static void onDeath(NumenPlayer body) {
        // A death event can arrive before REMOVE. Clear the Strata-side task slot here so
        // an operator cannot later cancel a task whose body has already died.
        VexOrderTask.releaseBody(body);
        VexDriver.releaseBody(body);
        StrataTasks.clear(body.getUUID());
        SurvivalPlans.Snapshot recovery = SurvivalPlans.onDeath(body);
        StrataMod.LOG.info("[strata] companion_death name={} uuid={} survivalStage={} deaths={} lastDeath={}",
                body.getName().getString(), body.getUUID(), recovery.stage(), recovery.deaths(), recovery.lastDeath());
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
