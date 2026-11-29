package com.strata;

import com.dwinovo.numen.api.CompanionEvent;
import com.dwinovo.numen.api.NumenApi;
import com.strata.api.StrataProbeApi;
import com.strata.command.StrataCommands;
import com.strata.event.StrataEvents;
import com.strata.probe.DigProbeTask;
import com.strata.probe.DigProbeTaskRecord;
import com.strata.probe.ProbeTask;
import com.strata.probe.ProbeTaskRecord;
import com.strata.probe.UseProbeTask;
import com.strata.probe.UseProbeTaskRecord;

/**
 * The single registration block Strata puts through the Numen public gate.
 *
 * <p>Everything registered here is withdrawn together when an operator switches the
 * plugin off or the scripts reload, so this method must be safe to run again. The gate
 * is opened from the mod initializer, which Numen API tolerates at any time.
 *
 * <p>The public plugin gate owns task runners, events, Lua capabilities and operator
 * commands. The experimental tactical reflex is registered separately through the
 * public {@code BrainChains} seam during mod initialization, because Numen builds one
 * chain instance per body after initialization.
 */
final class StrataPlugin {

    private StrataPlugin() {}

    static void setup(NumenApi numen) {
        StrataMod.LOG.info("[strata] Numen gate opened; registering the Phase 1 capability surface");

        // A task runner is the only gate entry that makes a Strata task executable on
        // the Numen body. The record is the task's identity; the runner builds its
        // per-tick executor.
        numen.taskRunner(ProbeTaskRecord.class, ProbeTask::new);
        numen.taskRunner(DigProbeTaskRecord.class, DigProbeTask::new);
        numen.taskRunner(UseProbeTaskRecord.class, UseProbeTask::new);

        // Observation surface. These are read-only notifications fired on the server
        // main thread; handlers must not advance tasks or block.
        numen.on(CompanionEvent.SPAWN, StrataEvents::onSpawn);
        numen.on(CompanionEvent.REMOVE, StrataEvents::onRemove);
        numen.on(CompanionEvent.DEATH, StrataEvents::onDeath);
        numen.on(CompanionEvent.TASK_FINISHED, StrataEvents::onTaskFinished);
        numen.on(CompanionEvent.RUN_STARTED, StrataEvents::onRunStarted);
        numen.on(CompanionEvent.RUN_ENDED, StrataEvents::onRunEnded);

        // The Lua-facing group. Phase 1 proves the group is registered, described and
        // callable; later phases add the real capabilities here.
        numen.api("probe", "Strata compatibility probe: deterministic walks that prove the task runner and body port are wired.",
                StrataProbeApi.class);

        // A mailbox event type, so Strata can report its own facts to the brain later.
        numen.registerEventType("strata_probe", false);

        // Operator entry point: /numen strata probe
        numen.command(StrataCommands.probe());
    }
}
