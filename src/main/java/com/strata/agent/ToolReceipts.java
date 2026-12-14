package com.strata.agent;

import com.dwinovo.numen.api.agent.llm.ConvoState.Msg;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;

import java.util.List;

/** Reuse only a paired result from this chain. Providers can recycle IDs on a new user turn. */
public final class ToolReceipts {
    private ToolReceipts() {}

    public static String lookup(List<Msg> history, LlmToolCall call) {
        if (call.id() == null || call.id().isBlank()) return null;
        String result = null;
        for (int i = history.size() - 1; i >= 0; i--) {
            Msg msg = history.get(i);
            if (msg instanceof Msg.User || msg instanceof Msg.Halt) break;
            if (msg instanceof Msg.Tool tool && call.id().equals(tool.toolCallId())) result = tool.content();
            if (result != null && msg instanceof Msg.Assistant response) {
                return response.turn().toolCalls().contains(call) ? result : null;
            }
        }
        return null;
    }
}
