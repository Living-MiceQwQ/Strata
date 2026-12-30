package com.strata.event;

import com.dwinovo.numen.api.CompanionEvent;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.StrataMod;
import com.strata.body.NumenBodies;
import com.strata.probe.ProbeTaskRecord;
import com.strata.survival.SurvivalPlans;
import com.strata.survival.SurvivalStage;
import com.strata.tactics.CombatEngagement;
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
        com.strata.agent.ProgramControl.spawned(body);
        NumenBodies.remember(body);
        com.strata.agent.Abilities.refresh(body);
        boolean survival = !body.isCreative() && !body.isSpectator();
        SurvivalPlans.Snapshot recovery = survival && SurvivalPlans.enabled() ? SurvivalPlans.onSpawn(body) : null;
        StrataMod.LOG.info("[strata] companion_spawn name={} uuid={} owner={} at={}",
                body.getName().getString(), body.getUUID(), body.ownerName(), body.blockPosition().toShortString());
        if (recovery != null && recovery.recovering()) {
            StrataMod.LOG.info("[strata-survival] death recovery resumed uuid={} deaths={} lastDeath={}",
                    body.getUUID(), recovery.deaths(), recovery.lastDeath());
        }

        boolean probeEnabled = Boolean.getBoolean("strata.spawn-probe.enabled");
        boolean survivalActive = recovery != null && recovery.stage() != SurvivalStage.IDLE
                && recovery.stage() != SurvivalStage.COMPLETE;
        if (survival && probeEnabled && !survivalActive) {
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
        com.strata.api.ChildPrograms.invalidate(body);
        com.strata.pickup.PickupDecisions.discard(body);
        VexOrderTask.releaseBody(body);
        CombatEngagement.of(body).release();
        VexDriver.releaseBody(body);
        NumenBodies.forget(body);
        com.strata.agent.Abilities.forget(body);
        StrataTasks.clear(body.getUUID());
        StrataMod.LOG.info("[strata] companion_remove name={} uuid={}", body.getName().getString(), body.getUUID());
    }

    public static void onDeath(NumenPlayer body) {
        com.strata.agent.ProgramControl.died(body);
        com.strata.api.ChildPrograms.invalidate(body);
        com.dwinovo.numen.api.program.ServerPrograms.stop(body);
        // ServerPrograms.stop only cancels the script. Release detached jobs and movement too.
        com.strata.agent.Abilities.stop(body);
        com.strata.pickup.PickupDecisions.discard(body);
        StrataTasks.clear(body.getUUID());
        if (!body.isCreative() && !body.isSpectator() && SurvivalPlans.enabled()) {
            SurvivalPlans.Snapshot recovery = SurvivalPlans.onDeath(body);
            StrataMod.LOG.info("[strata] companion_death name={} uuid={} survivalStage={} deaths={} lastDeath={}",
                    body.getName().getString(), body.getUUID(), recovery.stage(), recovery.deaths(), recovery.lastDeath());
        } else {
            StrataMod.LOG.info("[strata] companion_death name={} uuid={}", body.getName().getString(), body.getUUID());
        }
    }

    public static void onTaskFinished(CompanionEvent.TaskFinished finished) {
        com.strata.api.ChildPrograms.terminal(finished.companion().getUUID(), finished.taskId(), finished.status());
        StrataTasks.finished(finished.companion().getUUID(), finished.taskId());
        StrataMod.LOG.info("[strata] task_finished id={} task={} status={} result={} body={}",
                finished.taskId(), finished.task(), finished.status(), finished.result(), finished.companion().getUUID());
    }

    public static void onRunStarted(CompanionEvent.RunStarted started) {
        StrataMod.LOG.info("[strata] run_started id={}", started.runId());
    }

    public static void onRunEnded(CompanionEvent.RunEnded ended) {
        StrataMod.LOG.info("[strata] run_ended id={} outcome={} reason={}",
                ended.runId(), ended.outcome(), ended.reason());
    }
}
