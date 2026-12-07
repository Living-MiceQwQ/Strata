package com.strata;

import com.dwinovo.numen.api.CompanionEvent;
import com.dwinovo.numen.api.NumenApi;
import com.strata.api.StrataProbeApi;
import com.strata.api.StrataSurvivalApi;
import com.strata.api.StrataVexApi;
import com.strata.command.StrataCommands;
import com.strata.event.StrataEvents;
import com.strata.probe.DigProbeTask;
import com.strata.probe.DigProbeTaskRecord;
import com.strata.probe.ProbeTask;
import com.strata.probe.ProbeTaskRecord;
import com.strata.probe.UseProbeTask;
import com.strata.probe.UseProbeTaskRecord;
import com.strata.survival.SurvivalPlans;
import com.strata.tactics.VexOrderRecord;
import com.strata.tactics.VexOrderTask;

import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Path;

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
        StrataMod.LOG.info("[strata] Numen gate opened; registering the survival capability surface");
        SurvivalPlans.configure(numen.configDir());

        // A task runner is the only gate entry that makes a Strata task executable on
        // the Numen body. The record is the task's identity; the runner builds its
        // per-tick executor.
        numen.taskRunner(ProbeTaskRecord.class, ProbeTask::new);
        numen.taskRunner(DigProbeTaskRecord.class, DigProbeTask::new);
        numen.taskRunner(UseProbeTaskRecord.class, UseProbeTask::new);
        numen.taskRunner(VexOrderRecord.class, VexOrderTask::new);

        Path content = FabricLoader.getInstance().getModContainer(StrataMod.MOD_ID)
                .flatMap(container -> container.findPath("numen"))
                .orElse(null);
        if (content == null) {
            throw new IllegalStateException("[strata] bundled numen/ content is missing");
        }
        numen.bundleContent(content);

        // Observation surface. These are read-only notifications fired on the server
        // main thread; handlers must not advance tasks or block.
        numen.on(CompanionEvent.SPAWN, StrataEvents::onSpawn);
        numen.on(CompanionEvent.REMOVE, StrataEvents::onRemove);
        numen.on(CompanionEvent.DEATH, StrataEvents::onDeath);
        numen.on(CompanionEvent.TASK_FINISHED, StrataEvents::onTaskFinished);
        numen.on(CompanionEvent.RUN_STARTED, StrataEvents::onRunStarted);
        numen.on(CompanionEvent.RUN_ENDED, StrataEvents::onRunEnded);

        // The Lua-facing groups. The probe remains available for compatibility checks,
        // while the survival group owns the first end-to-end task chain.
        numen.api("probe", "Strata compatibility probe: deterministic walks that prove the task runner and body port are wired.",
                StrataProbeApi.class);
        numen.api("survival", "Strata's survival vertical slice state: collect, craft, navigate, fight, retreat and recover after death.",
                StrataSurvivalApi.class);
        numen.api("vex", "VexBot execution on your own body. Use attack for combat, travel and follow for movement, "
                + "patrol or wander for exploration, mine for an explicit region, upkeep for combat supplies, "
                + "and skirmish for the original free-for-all behavior. "
                + "Use Numen for tasks such as general crafting and construction.", StrataVexApi.class);

        // A mailbox event type, so Strata can report its own facts to the brain later.
        numen.registerEventType("strata_probe", false);
        numen.registerEventType("strata_survival", false);

        // Operator entry point: /numen strata probe
        numen.command(StrataCommands.probe());
    }
}
