package com.strata.client;

import com.strata.agent.AgentSettings;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public final class StrataClient implements ClientModInitializer {
    public interface Host {
        void strata$receive(AgentSettings.State state);
    }

    @Override public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(AgentSettings.State.ID, (state, ctx) -> {
            if (ctx.client().screen instanceof Host host) host.strata$receive(state);
        });
    }
}
