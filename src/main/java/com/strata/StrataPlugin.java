package com.strata;

import com.dwinovo.numen.api.CompanionEvent;
import com.dwinovo.numen.api.NumenApi;
import com.strata.agent.ModelBody;
import com.strata.api.CraftingStationApi;
import com.strata.api.StrataSurvivalApi;
import com.strata.api.StrataVexApi;
import com.strata.command.StrataCommands;
import com.strata.event.StrataEvents;
import com.strata.navigation.ClearanceTools;
import com.strata.navigation.RouteAdvice;
import com.strata.pickup.PickupNeeds;
import com.strata.probe.DigProbeTask;
import com.strata.probe.DigProbeTaskRecord;
import com.strata.probe.ProbeTask;
import com.strata.probe.ProbeTaskRecord;
import com.strata.probe.UseProbeTask;
import com.strata.probe.UseProbeTaskRecord;
import com.strata.survival.SurvivalPlans;
import com.strata.survival.SurvivalSupplies;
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
        StrataMod.LOG.info("[strata] Numen gate opened");
        SurvivalPlans.configure(numen.configDir());

        // A task runner is the only gate entry that makes a Strata task executable on
        // the Numen body. The record is the task's identity; the runner builds its
        // per-tick executor.
        numen.taskRunner(ProbeTaskRecord.class, ProbeTask::new);
        numen.taskRunner(DigProbeTaskRecord.class, DigProbeTask::new);
        numen.taskRunner(UseProbeTaskRecord.class, UseProbeTask::new);
        numen.taskRunner(VexOrderRecord.class, VexOrderTask::new);

        numen.bundleContent(content("numen-work"));
        numen.codec(com.strata.api.CreativeApi.Cells.class, com.strata.api.CreativeApi.CODEC);
        numen.api("library", "Module scope: numen.module.save keeps code in this world. Cross-world reuse requires explicit review.", com.strata.api.LibraryApi.class);
        numen.api("creative", "Remote design edits and contact pickup.", com.strata.api.CreativeApi.class);
        numen.api("observe", "Read loaded regions and watch players.", com.strata.api.ObserveApi.class);
        numen.registerEventType("strata_watch", true);
        numen.api("subagent", "Delegate to your own Numen companions.", com.strata.api.SubagentApi.class);
        numen.registerEventType("strata_delegate", true);
        numen.api("move", "Travel to a destination by ground, boat or elytra.", com.strata.api.TravelApi.class);
        numen.api("plan", "Plan during background work.", com.strata.api.PlanApi.class);
        numen.api("travel_state", "Portal confirmation.", com.strata.agent.PassiveWaits.class);
        numen.api(CraftingStationApi.GROUP, "Crafting station access.", CraftingStationApi.class);
        if (SurvivalPlans.enabled()) {
            numen.bundleContent(content("numen"));
            numen.api("survival_state", "Survival workflow state.", StrataSurvivalApi.class);
            numen.registerEventType("strata_survival", false);
        }

        // Observation surface. These are read-only notifications fired on the server
        // main thread; handlers must not advance tasks or block.
        numen.on(CompanionEvent.SPAWN, StrataEvents::onSpawn);
        numen.on(CompanionEvent.REMOVE, StrataEvents::onRemove);
        numen.on(CompanionEvent.DEATH, StrataEvents::onDeath);
        numen.on(CompanionEvent.TASK_FINISHED, StrataEvents::onTaskFinished);
        numen.on(CompanionEvent.RUN_STARTED, StrataEvents::onRunStarted);
        numen.on(CompanionEvent.RUN_ENDED, StrataEvents::onRunEnded);

        numen.api("vex", "Fight, follow or retreat.", StrataVexApi.functions());

        // A mailbox event type, so Strata can report its own facts to the brain later.
        numen.registerEventType("strata_probe", false);
        ClearanceTools.register(numen);
        SurvivalSupplies.register(numen);
        PickupNeeds.register(numen);
        numen.api("spawners", "Preselect spawner handling.", com.strata.tactics.SpawnerPolicy.class);
        RouteAdvice.register(numen);
        com.strata.agent.LootWatch.register(numen);
        com.strata.agent.ProgramControl.register(numen);
        com.strata.tactics.EndCrystalNotice.register(numen);
        numen.contributeBodyState(ModelBody::describe);

        // Operator entry point: /numen strata probe
        numen.command(StrataCommands.probe());
    }

    private static Path content(String resource) {
        return FabricLoader.getInstance().getModContainer(StrataMod.MOD_ID)
                .flatMap(container -> container.findPath(resource))
                .orElseThrow(() -> new IllegalStateException("[strata] bundled content is missing: " + resource));
    }
}
