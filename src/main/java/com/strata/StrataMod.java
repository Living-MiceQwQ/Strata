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
        BrainChains.register(22, BlastAvoidanceChain::new);
        BrainChains.register(23, ProjectileDefenseChain::new);
        BrainChains.register(24, FireEscapeChain::new);
        BrainChains.register(29, VexCombatChain::new);
        ReflexRegistry.register(new PolicyReflex(FireEscapeChain.ID, "脱离火焰和熔岩并自行灭火"));
        ReflexRegistry.register(new PolicyReflex(BlastAvoidanceChain.ID, "躲避即将发生的爆炸"));
        ReflexRegistry.register(new PolicyReflex(ProjectileDefenseChain.ID, "格挡或反弹即将命中的弹射物"));
        ReflexRegistry.register(new PolicyReflex(VexCombatChain.ID, "自动战斗自卫"));
        LOG.info("[strata] initializing; namespace={} vexEnabled={} pvpEnabled={} tacticalChainOrder=29 brainChains={}",
                MOD_ID, TacticalSettings.enabled(), TacticalSettings.pvpEnabled(), BrainChains.size());
        ServerTickEvents.END_SERVER_TICK.register(GearReplacement::tick);
        ServerTickEvents.END_SERVER_TICK.register(SurvivalSupplies::tick);
        NumenPlugins.register(MOD_ID, StrataPlugin::setup);
    }
}
