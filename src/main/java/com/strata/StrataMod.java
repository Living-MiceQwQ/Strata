package com.strata;

import com.dwinovo.numen.api.NumenPlugins;
import com.dwinovo.numen.api.task.BrainChains;
import com.dwinovo.numen.api.task.reflex.PolicyReflex;
import com.dwinovo.numen.api.task.reflex.ReflexRegistry;
import com.strata.survival.FireEscapeChain;
import com.strata.survival.GearReplacement;
import com.strata.survival.SurvivalSupplies;
import com.strata.tactics.BlastAvoidanceChain;
import com.strata.tactics.ProjectileDefenseChain;
import com.strata.tactics.TacticalSettings;
import com.strata.tactics.VexCombatChain;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Strata's Fabric entry point.
 *
 * <p>Strata is a Numen plugin, not a second body implementation. This initializer adds
 * the experimental tactical chain through Numen's public chain seam and hands the rest
 * of Strata's capability registrations to the public plugin gate. Numen owns the
 * companion body, the tick scheduler and the permission layer.
 */
public final class StrataMod implements ModInitializer {

    public static final String MOD_ID = "strata";
    public static final Logger LOG = LoggerFactory.getLogger("Strata");

    @Override
    public void onInitialize() {
        // Brain instances are created after mod initialization. Registering through the
        // public chain seam lets the same-body tactical backend sit between Numen's flee
        // and native mob-defense chains without forking Numen internals.
        for (String id : java.util.List.of("strata", "numen", "vexbot")) {
            net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(id).ifPresent(mod -> {
                String fingerprint = "dev";
                try {
                    var files = mod.getOrigin().getPaths();
                    if (files.size() == 1 && java.nio.file.Files.isRegularFile(files.getFirst())) {
                        var sha = java.security.MessageDigest.getInstance("SHA-256");
                        try (var stream = new java.security.DigestInputStream(
                                java.nio.file.Files.newInputStream(files.getFirst()), sha)) {
                            stream.transferTo(java.io.OutputStream.nullOutputStream());
                        }
                        fingerprint = java.util.HexFormat.of().formatHex(sha.digest());
                    }
                } catch (Exception unavailable) {
                    fingerprint = "unknown";
                }
                LOG.info("[strata-version] mod={} version={} sha256={} effects=1 pickupThresholdTicks=300 crystalGuard=1",
                        id, mod.getMetadata().getVersion().getFriendlyString(), fingerprint);
            });
        }
        BrainChains.register(22, BlastAvoidanceChain::new);
        BrainChains.register(23, ProjectileDefenseChain::new);
        BrainChains.register(24, FireEscapeChain::new);
        BrainChains.register(29, VexCombatChain::new);
        BrainChains.register(30, com.strata.tactics.SpawnerChain::new);
        ReflexRegistry.register(new PolicyReflex(FireEscapeChain.ID, "脱离火焰和熔岩并自行灭火"));
        ReflexRegistry.register(new PolicyReflex(BlastAvoidanceChain.ID, "躲避即将发生的爆炸"));
        ReflexRegistry.register(new PolicyReflex(ProjectileDefenseChain.ID, "格挡或反弹即将命中的弹射物"));
        ReflexRegistry.register(new PolicyReflex(VexCombatChain.ID, "自动战斗自卫"));
        LOG.info("[strata] initializing; namespace={} vexEnabled={} tacticalChainOrder=29 brainChains={}",
                MOD_ID, TacticalSettings.enabled(), BrainChains.size());
        com.strata.agent.AgentSettings.register();
        ServerTickEvents.START_SERVER_TICK.register(com.strata.agent.Abilities::tick);
        ServerTickEvents.END_SERVER_TICK.register(GearReplacement::tick);
        ServerTickEvents.END_SERVER_TICK.register(SurvivalSupplies::tick);
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED.register(
                com.strata.tactics.PlayerCombat::start);
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(
                server -> {
                    com.strata.tactics.PlayerCombat.stop();
                    com.strata.agent.AgentAccess.clear();
                    com.strata.pickup.PickupDecisions.reset();
                });
        NumenPlugins.register(MOD_ID, StrataPlugin::setup);
    }
}
