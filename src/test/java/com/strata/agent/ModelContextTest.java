package com.strata.agent;

import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModelContextTest {
    @Test void correctOnlyGeneratedHandAccounting() {
        String note = "holding (already counted above)=main ";
        String input = "<inventory>\nempty slots=8 of 36\n" + note + "bread, off shield</inventory><note>" + note + "</note>";
        String result = ModelContext.runtime(input);
        assertTrue(result.contains("main included, offhand separate"));
        assertTrue(result.endsWith("<note>" + note + "</note>"));
    }

    @Test void repeatedErrorsKeepLatestAndLeaveReceiptsIntact() {
        String failure = "{\"success\":false,\"message\":\"" + "no_path ".repeat(42) + "\"}";
        var messages = new ArrayList<ConvoState.Msg>();
        for (int i=0;i<35;i++) messages.add(new ConvoState.Msg.Tool("call"+i,failure));
        var projected = ModelContext.project(messages);
        assertEquals(failure, ((ConvoState.Msg.Tool)projected.getFirst()).content());
        assertTrue(((ConvoState.Msg.Tool)projected.get(1)).content().contains("Occurrences from here: 34"));
        assertEquals(failure,((ConvoState.Msg.Tool)projected.getLast()).content());
        assertEquals(failure,((ConvoState.Msg.Tool)messages.getFirst()).content());
    }

    @Test void ownerRequestAndRecentEffectsProtectOlderEvidence() {
        String read = "{\"success\":true,\"message\":\"ok stdout: " + "read".repeat(100) + "\"}";
        String effect = read.replace("stdout:", "recent_effects stdout:");
        var messages = new ArrayList<ConvoState.Msg>();
        messages.add(new ConvoState.Msg.Tool("old",read));
        messages.add(new ConvoState.Msg.User("<query>another task</query>"));
        for (int i=0;i<39;i++) messages.add(new ConvoState.Msg.Tool("effect"+i,effect));
        messages.add(new ConvoState.Msg.Tool("new",read));
        assertEquals(messages, ModelContext.project(messages));
    }

    @Test void repeatedHelpPreservesNewestAndErrors() {
        var receipt = new JsonObject();
        receipt.addProperty("success", true);
        receipt.addProperty("message", "ok · 1 call · 0 s\nstdout:\n---@class " + "doc".repeat(200));
        var help = receipt.toString();
        var failed = help.replace("true", "false");
        var projected = ModelContext.project(List.of(new ConvoState.Msg.Tool("1", help),
                new ConvoState.Msg.Tool("2", failed), new ConvoState.Msg.Tool("3", failed),
                new ConvoState.Msg.Tool("4", help)));
        var old = (ConvoState.Msg.Tool)projected.getFirst();
        assertEquals("1", old.toolCallId());
        assertTrue(old.content().length() < 200);
        assertEquals(failed, ((ConvoState.Msg.Tool)projected.get(1)).content());
        assertEquals(help, ((ConvoState.Msg.Tool)projected.getLast()).content());
    }

    @Test
    void reportsTheMatchingPausedTaskWithoutTheOxygenCountdown() {
        String runtime = "<runtime_state><current_task id=\"t7\" tool=\"strata.move.travel\" state=\"running\""
                + " standing=\"false\" elapsed_s=\"9\">walking. This background call is ACTIVE and will send a"
                + " task_finished event when it ends.</current_task><location dimension=\"minecraft:overworld\"/>"
                + "<body_task_pause id=\"t7\" by=\"breath\"/><water>In water, head under water; air left 4s.</water></runtime_state>";
        String rendered = ModelContext.runtime(runtime);
        assertTrue(rendered.contains("state=\"paused\" by=\"breath\""));
        assertTrue(rendered.contains("minecraft:overworld"));
        assertTrue(rendered.contains("<water>In water, head under water.</water>"));
        assertFalse(rendered.contains("is ACTIVE"));
        assertFalse(rendered.contains("body_task_pause"));
        assertTrue(ModelContext.runtime(runtime.replace("id=\"t7\" by=", "id=\"t4\" by=")).contains("state=\"running\""));
    }

    @Test
    void correctsAnInterruptedReceiptAndPreservesTheInjuryAndOwnerMessage() {
        var owner = new ConvoState.Msg.User("Keep mining if you can. I am at 14 HP.");
        String events = """
                <events>
                <event kind="program_stopped" program="a">Cut off; t8 keeps running.</event>
                <event kind="hungry">hunger 4/20</event>
                <event kind="targeted">decide whether to fight</event>
                <event kind="companion_hurt" hp="7/20">Now at 7/20 HP; decide now whether to fight back, fall back, or break line of sight</event>
                <event kind="task_finished" id="t8" status="interrupted">I died</event>
                </events>""";
        var history = List.<ConvoState.Msg>of(owner, new ConvoState.Msg.User(events));
        var outgoing = ModelContext.project(history);
        assertEquals(owner, outgoing.get(0));
        String facts = ((ConvoState.Msg.User) outgoing.get(1)).content();
        assertTrue(facts.contains("t8 was interrupted"));
        assertTrue(facts.contains("hp=\"7/20\">Now at 7/20 HP"));
        assertFalse(facts.contains("hunger"));
        assertFalse(facts.contains("decide"));
        assertEquals(events, ((ConvoState.Msg.User) history.get(1)).content());
    }

    @Test
    void shortensOldStdoutWithoutRemovingTheToolResultOrItsStatus() {
        var json = new JsonObject();
        json.addProperty("success", false);
        json.addProperty("message", "The script failed.\nstderr:\nTask t3 timed out at 5/10.\nstdout:\n" + "debug\n".repeat(600));
        var history = new ArrayList<ConvoState.Msg>();
        history.add(new ConvoState.Msg.Tool("pair", json.toString()));
        for (int n = 0; n < 32; n++) {
            history.add(new ConvoState.Msg.User("Recent message " + n));
        }
        var result = (ConvoState.Msg.Tool) ModelContext.project(history).getFirst();
        var projected = JsonParser.parseString(result.content()).getAsJsonObject();
        assertEquals("pair", result.toolCallId());
        assertFalse(projected.get("success").getAsBoolean());
        assertTrue(projected.get("message").getAsString().contains("Task t3 timed out at 5/10"));
        assertEquals("ate porkchop — HP 9 (+1)", ModelContext.mealMessage("ate porkchop — hunger 20/20 (+8), HP 9 (+1)"));
        assertFalse(ModelContext.mealMessage("ate porkchop — hunger 20/20 (+8)").contains("hunger"));
        assertTrue(result.content().length() < json.toString().length());
    }
}
