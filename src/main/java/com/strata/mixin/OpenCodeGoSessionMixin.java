package com.strata.mixin;

import com.dwinovo.numen.api.agent.http.CancelToken;
import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.llm.LlmEndpoint;
import com.dwinovo.numen.api.agent.llm.NumenLlmClient;
import com.dwinovo.numen.api.agent.provider.IToolSpec;
import com.strata.StrataMod;
import net.fabricmc.loader.api.FabricLoader;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

@Mixin(value = NumenLlmClient.class, remap = false)
abstract class OpenCodeGoSessionMixin {

    @Unique private static final String SESSION_HEADER = "x-opencode-session";
    @Unique private static final String USER_AGENT_HEADER = "User-Agent";
    @Unique private static final String PROBE_SESSION = "ses_" + UUID.randomUUID().toString().replace("-", "");
    @Unique private static final String USER_AGENT = FabricLoader.getInstance().getModContainer(StrataMod.MOD_ID)
            .map(mod -> "Strata/" + mod.getMetadata().getVersion().getFriendlyString()).orElse("Strata");

    @Shadow @Final private LlmEndpoint endpoint;

    @Inject(method = "chatStreaming", at = @At("HEAD"), cancellable = true)
    private void strata$sendOpenCodeGoSession(List<ConvoState.Msg> messages, Collection<? extends IToolSpec> tools,
                                             String systemPrompt, String sessionId, CancelToken cancel,
                                             Consumer<NumenLlmClient.Delta> onDelta,
                                             CallbackInfoReturnable<CompletableFuture<NumenLlmClient.ChatResult>> callback) {
        if (!"opencode-go".equals(endpoint.providerId())) {
            return;
        }

        String goSession = sessionId == null || sessionId.isBlank() ? PROBE_SESSION
                : "ses_" + UUID.nameUUIDFromBytes(sessionId.getBytes(StandardCharsets.UTF_8)).toString().replace("-", "");
        if (goSession.equals(endpoint.headers().get(SESSION_HEADER))
                && USER_AGENT.equals(endpoint.headers().get(USER_AGENT_HEADER))) {
            return;
        }

        // Numen reuses clients by endpoint value and carries those headers through every retry.
        Map<String, String> headers = new HashMap<>(endpoint.headers());
        headers.keySet().removeIf(name -> name.equalsIgnoreCase(SESSION_HEADER) || name.equalsIgnoreCase(USER_AGENT_HEADER));
        headers.put(SESSION_HEADER, goSession);
        headers.put(USER_AGENT_HEADER, USER_AGENT);
        LlmEndpoint goEndpoint = new LlmEndpoint(endpoint.providerId(), endpoint.baseUrl(), headers, endpoint.apiKey(),
                endpoint.proxy(), endpoint.model(), endpoint.contextWindow(), endpoint.compat(), endpoint.options(),
                endpoint.reserveTokens(), endpoint.keepRecentTokens());
        callback.setReturnValue(NumenLlmClient.forEndpoint(goEndpoint)
                .chatStreaming(messages, tools, systemPrompt, sessionId, cancel, onDelta));
    }
}
