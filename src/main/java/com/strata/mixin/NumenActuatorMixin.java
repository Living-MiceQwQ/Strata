package com.strata.mixin;

import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.mcp.server.ServerActuator;
import com.google.gson.JsonParser;
import com.strata.agent.ControlChannel;
import com.strata.agent.ProgramControl;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.*;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.*;

@Mixin(value=ServerActuator.class,remap=false)
abstract class NumenActuatorMixin implements ControlChannel {
    @Shadow @Final private MinecraftServer server;
    @Shadow @Final private UUID owner;

    @Unique private CompletableFuture<String> strata$owned(UUID companion, Function<NumenPlayer,CompletableFuture<String>> fn) {
        return CompletableFuture.supplyAsync(() -> {
            var body=NumenPlayer.findByUuid(server,companion);
            if (body==null || !owner.equals(body.getOwnerUuid()))
                return CompletableFuture.completedFuture(ToolOutcome.failure("Companion unavailable"));
            return fn.apply(body);
        },server).thenCompose(Function.identity());
    }
    @Override public CompletableFuture<String> strata$control(UUID id,String args) {
        return strata$owned(id,b -> CompletableFuture.completedFuture(ProgramControl.of(b).control(b,
                JsonParser.parseString(args).getAsJsonObject())));
    }
    @Override public CompletableFuture<String> strata$run(UUID id,int seconds,String jsonArgs,Supplier<CompletableFuture<String>> launch) {
        return strata$owned(id,b -> ProgramControl.of(b).run(b,seconds,jsonArgs,launch));
    }
}
