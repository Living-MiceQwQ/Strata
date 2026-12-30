package com.strata.mixin;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.inbox.EventQueue.Entry;
import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.loop.AgentLoop;
import com.dwinovo.numen.api.agent.loop.HaltReason;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.strata.agent.InboxPort;
import com.strata.agent.InboxGuard;
import com.strata.agent.ToolReceipts;
import com.dwinovo.numen.api.agent.loop.ToolPort;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import java.util.ArrayList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashSet;
import java.util.List;

@Mixin(value = AgentLoop.class, remap = false)
abstract class NumenAgentInboxMixin {
    @Shadow @Final private EventQueue inbox;
    @Shadow @Final private String name;

    // Don't launch an autonomous turn for routine events on an unbound, directly driven helper.
    // Keep the inbox, owner messages, and control operations intact.
    @WrapOperation(method = "step", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/api/agent/inbox/EventQueue$Ripeness;ripe()Z"))
    private boolean strata$mayWake(EventQueue.Ripeness ready, Operation<Boolean> original) {
        if (!original.call(ready)) return false;
        java.util.UUID id;
        try { id = java.util.UUID.fromString(name); }
        catch (IllegalArgumentException ignored) { return true; }
        if (com.strata.agent.AgentAccess.parentOf(id) == null) return true;
        if (com.dwinovo.numen.api.program.ServerPrograms.running(id)) return false;
        return com.dwinovo.numen.api.brain.CompanionLoops.get(id)
                .map(loop -> loop.bound(com.dwinovo.numen.api.brain.Slot.PROVIDER) != null).orElse(false)
                || inbox.entries().stream().anyMatch(e -> "query".equals(e.type()));
    }

    @Shadow @Final private ConvoState transcript;

    @ModifyVariable(method = "push", at = @At("HEAD"), argsOnly = true)
    private List<Entry> strata$unique(List<Entry> input) {
        var seen = new HashSet<String>();
        var port = (InboxPort) (Object) inbox;
        return input.stream().filter(e -> e.id() == null || seen.add(e.id()) && !port.strata$duplicate(e.id())).toList();
    }

    @WrapOperation(method = "push", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/api/agent/inbox/EventQueue;push(Ljava/lang/String;Ljava/lang/String;JZ)Z"))
    private boolean strata$keepId(EventQueue queue, String type, String text, long now, boolean urgent,
                                   Operation<Boolean> original, @Local Entry source) {
        return ((InboxPort) (Object) queue).strata$offer(new Entry(type, text, now, urgent, null, source.id()));
    }

    @ModifyVariable(method = "inject", at = @At("HEAD"), argsOnly = true)
    private List<Entry> strata$skipRestoredInput(List<Entry> batch) {
        String last = transcript.lastMessage() instanceof ConvoState.Msg.User user ? user.content() : null;
        return ((InboxPort) (Object) inbox).strata$unseen(batch, last).stream()
                .map(com.strata.pickup.PickupDecisions::fresh).collect(java.util.stream.Collectors.toCollection(ArrayList::new));
    }

    @Inject(method = "onModel", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lcom/dwinovo/numen/api/agent/llm/ConvoState;addAssistant(Lcom/dwinovo/numen/api/agent/provider/AssistantTurn;)V"))
    private void strata$accepted(CallbackInfo ci) {
        ((InboxPort) (Object) inbox).strata$acknowledge();
    }

    @WrapOperation(method = "onModel", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/api/agent/loop/ToolPort;run(Ljava/util/List;Lcom/dwinovo/numen/api/agent/loop/ToolPort$Sink;)V"))
    private void strata$tools(ToolPort tools, List<LlmToolCall> calls, ToolPort.Sink sink, Operation<Void> invoke) {
        if (!InboxGuard.PROTECT) {
            invoke.call(tools, calls, sink);
            return;
        }
        var history = transcript.snapshot();
        var fresh = new ArrayList<LlmToolCall>();
        var seen = new HashSet<String>();
        boolean blocked = ((InboxPort) (Object) inbox).strata$blocked();
        for (var call : calls) {
            if (call.id() != null && !call.id().isBlank() && !seen.add(call.id())) continue;
            String result = ToolReceipts.lookup(history, call);
            if (result == null && !blocked) {
                fresh.add(call);
                continue;
            }
            sink.started(call);
            sink.finished(call, result != null ? result : "{\"error\":\"inbox storage unavailable, task deferred\"}");
        }
        if (fresh.isEmpty()) sink.settled();
        else invoke.call(tools, fresh, sink);
    }

    @Inject(method = "halt(Lcom/dwinovo/numen/api/agent/loop/HaltReason;Ljava/lang/String;)V", at = @At("HEAD"))
    private void strata$cut(HaltReason reason, String detail, CallbackInfo ci) {
        if (reason == HaltReason.OWNER_STOP || reason == HaltReason.DEATH || reason == HaltReason.REMOVED)
            ((InboxPort) (Object) inbox).strata$acknowledge();
    }
}
