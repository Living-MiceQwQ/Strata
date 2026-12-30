package com.strata.mixin;

import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.mcp.server.ExternalHands;
import com.dwinovo.numen.mcp.server.McpHost;
import com.google.gson.JsonObject;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.strata.agent.ControlChannel;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.Consumer;

@Mixin(targets="com.dwinovo.numen.api.mcp.server.ExternalHost$Call",remap=false)
abstract class NumenExternalCallMixin {
    @Shadow @Final private ExternalHands hands;
    @Shadow @Final private JsonObject args;
    @Shadow @Final private int timeoutSeconds;
    @Shadow private UUID resolve() throws Exception { throw new AssertionError(); }
    @Shadow abstract McpHost.Result text(String text,boolean error);

    // The host has already restricted channel tokens. Use its normal token-scoped resolver.
    @Inject(method="invoke",at=@At("HEAD"),cancellable=true)
    private void strata$control(String name,CallbackInfoReturnable<McpHost.Result> ci) throws Exception {
        if (!name.equals("control")) return;
        UUID id=resolve();
        if (id==null || !(hands instanceof ControlChannel channel)) {
            ci.setReturnValue(text("Companion unavailable",true));
            return;
        }
        String value=channel.strata$control(id,args.toString()).get(5,TimeUnit.SECONDS);
        ci.setReturnValue(text(ToolOutcome.modelText(value),ToolOutcome.failed(value)));
    }

    @WrapOperation(method="invoke",at=@At(value="INVOKE",target="Lcom/dwinovo/numen/api/mcp/server/ExternalHands;invoke(Ljava/util/UUID;Ljava/lang/String;Ljava/lang/String;Ljava/util/function/Consumer;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<String> strata$track(ExternalHands target, UUID id,String name,String json,
            Consumer<String> progress,Operation<CompletableFuture<String>> original) {
        if (name.equals("lua") && target instanceof ControlChannel channel)
            return channel.strata$run(id,timeoutSeconds,json,() -> original.call(target,id,name,json,progress));
        return original.call(target,id,name,json,progress);
    }
}
