package com.strata;

import com.dwinovo.numen.api.NumenPlugins;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Strata's Fabric entry point.
 *
 * <p>Strata is a Numen plugin, not a second body implementation: the only thing this
 * initializer does is hand Strata's capability registrations to the Numen public gate
 * ({@link NumenPlugins#register(String, com.dwinovo.numen.api.NumenPlugin)}). Numen owns the
 * companion body, the tick scheduler and the permission layer; Strata contributes tools,
 * tasks, reflexes, events and memory on top.
 */
public final class StrataMod implements ModInitializer {

    public static final String MOD_ID = "strata";
    public static final Logger LOG = LoggerFactory.getLogger("Strata");

    @Override
    public void onInitialize() {
        LOG.info("[strata] initializing; registering the Numen plugin namespace '{}'", MOD_ID);
        NumenPlugins.register(MOD_ID, StrataPlugin::setup);
    }
}
