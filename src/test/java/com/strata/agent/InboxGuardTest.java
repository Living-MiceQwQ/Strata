package com.strata.agent;

import com.dwinovo.numen.api.agent.inbox.EventQueue.Entry;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class InboxGuardTest {
    private final List<Entry> queue = new ArrayList<>();
    private final InboxGuard guard = new InboxGuard(4);
    private int seq;

    private void push(String kind, String text, boolean urgent) {
        guard.offer(queue, new Entry(kind, text, ++seq, urgent, null, "e" + seq));
    }

    @Test void stormPreservesCriticalOrderAndDoesNotHideFailures() {
        push("query", "stop", true);
        for (int i = 0; i < 2000; i++) {
            push("reflex", "<event kind=\"reflex\" reflex=\"flee\" target=\"Zombie\">I pulled out of range of the mobs targeting me.</event>", false);
            if (i == 100) push("death", "died", true);
            if (i == 200) push("respawned", "back", true);
            if (i == 300) push("task_finished", "<event id=\"t9\">failed</event>", false);
            if (i == 400) push("reflex", "<event reflex=\"gear_replacement\">no spare</event>", false);
            if (i == 500) push("reflex", "<event reflex=\"flee\">need help</event>", true);
        }
        assertEquals(List.of("query","death","respawned","task_finished","reflex","reflex"),
                queue.stream().map(Entry::type).toList());
        assertTrue(queue.getLast().urgent());
        assertEquals(2000, guard.suppressed());
    }

    @Test void repeatedFailuresAndHurtAreScopedToOneTaskAndControlSegment() {
        for (int i = 0; i < 100; i++) {
            push("reflex", "<event reflex=\"flee\" target=\"Zombie\">tried to run but found no way out</event>", false);
            push("companion_hurt", "<event by=\"Spider\" hp=\"3/20\">3 HP</event>", false);
        }
        push("companion_hurt", "<event by=\"Skeleton\" hp=\"8/20\">8 HP</event>", false);
        assertEquals(2, queue.size());
        assertTrue(queue.getLast().text().contains("Skeleton"));
        assertTrue(queue.getLast().text().contains("min_hp=\"3/20\""));
        push("compact","compact",false);
        push("companion_hurt", "<event by=\"Spider\" hp=\"9/20\">9 HP</event>", false);
        assertEquals(4, queue.size());
        push("strata_route_advice","<event task_id=\"t2\" kind_of_advice=\"boat\">boat</event>",true);
        push("task_finished","<event id=\"t2\">done</event>",false);
        assertFalse(queue.stream().anyMatch(e -> e.type().equals("strata_route_advice")));
    }

    @Test void ordinaryOverflowLeavesCriticalEventsAndDistinctUnknownReportsAlone() {
        push("query", "stop", true);
        push("reflex", "<event reflex=\"future\">notice</event>", false);
        for (int i = 0; i < 50; i++) push("server_message", "chat " + i, false);
        assertEquals(List.of("query", "reflex", "server_message", "server_message", "server_message", "server_message"),
                queue.stream().map(Entry::type).toList());
        guard.offer(queue,queue.getFirst());
        assertEquals(6,queue.size());
    }

    @Test void restartRestoresUnacknowledgedBatchOnceAheadOfLaterEvents(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
        var file = dir.resolve("inbox.jsonl");
        var disk = com.dwinovo.numen.api.agent.inbox.JsonlJournal.atFile(file);
        var journal = new InboxJournal(disk);
        push("query","goal",true);
        journal.save(queue);
        journal.sent(List.copyOf(queue),List.of());
        queue.clear();
        push("death","later",true);
        journal.save(queue);
        var restarted = new InboxJournal(disk);
        var restored = restarted.load();
        assertEquals(List.of("goal","later"),restored.stream().map(Entry::text).toList());
        assertTrue(restarted.alreadyInjected(restored.getFirst(), "old preamble\ngoal"));
        assertFalse(restarted.alreadyInjected(restored.getLast(), "later"));
        restarted.sent(restored.subList(0,1),restored.subList(1,2));
        restarted.acknowledge(restored.subList(1,2));
        assertEquals(List.of("later"), new InboxJournal(disk).load().stream().map(Entry::text).toList());
    }

    @Test void longCriticalQueueKeepsOnlyOnePageOfHotBodiesAndSurvivesRestart(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
        var disk = com.dwinovo.numen.api.agent.inbox.JsonlJournal.atFile(dir.resolve("queue.jsonl"));
        var saved = new InboxJournal(disk);
        var entries = new InboxEntries(4);
        for (int i=0;i<66;i++) entries.add(new Entry("query","cmd "+i,i,true,null,"id"+i));
        assertEquals(4, entries.resident());
        saved.save(entries);
        assertEquals(entries, new InboxJournal(disk).load());
        for (int i=0;i<66;i++) assertEquals("cmd "+i, entries.removeFirst().text());
        assertTrue(entries.isEmpty());
    }

    @Test void repeatedToolIdCanReplayOnlyTheMatchingCompletedCall() {
        var c = new com.dwinovo.numen.api.agent.llm.ConvoState();
        var tool = new com.dwinovo.numen.api.agent.provider.LlmToolCall("call-1","lua","{\"code\":\"walk()\"}");
        c.addAssistant(new com.dwinovo.numen.api.agent.provider.AssistantTurn("",List.of(tool),null,null));
        assertNull(ToolReceipts.lookup(c.snapshot(),tool));
        c.addToolResult(tool.id(),"done");
        c.addAssistant(new com.dwinovo.numen.api.agent.provider.AssistantTurn("",List.of(tool),null,null));
        assertEquals("done", ToolReceipts.lookup(c.snapshot(),tool));
        var other = new com.dwinovo.numen.api.agent.provider.LlmToolCall("call-1","lua","{\"code\":\"attack()\"}");
        assertNull(ToolReceipts.lookup(c.snapshot(),other));
    }

    @Test void reportsAreScopedByBodyTaskAndGameTime() {
        Entry e = new Entry("reflex","<event reflex=\"mlg\">broke a fall with water</event>",1,false);
        guard.offer(queue,e,"t1",100);
        guard.offer(queue,e,"t1",139);
        assertEquals(2,guard.windows().getFirst().count());
        guard.offer(queue,e,"t1",179);
        assertEquals(1,guard.windows().getFirst().count());
        guard.offer(queue,e,"t2",180);
        assertEquals(2,guard.windows().size());
        for(int i=0;i<60;i++) guard.offer(queue,e,"other"+i,181+i);
        assertEquals(32,guard.windows().size());
        push("dimension_change","changed",false);
        assertTrue(guard.windows().isEmpty());
        assertEquals(1,queue.size());
    }

    @Test void genuineEscalationAndClearRemainVisible() {
        push("reflex","<event reflex=\"breath\">cannot surface</event>",false);
        push("reflex","<event reflex=\"breath\">cannot surface</event>",true);
        push("reflex","<event reflex=\"breath\">cannot surface</event>",true);
        push("clear","clear",false);
        push("reflex","<event reflex=\"breath\">cannot surface</event>",true);
        assertEquals(List.of(false,true,false,true),queue.stream().map(Entry::urgent).toList());
    }

    @Test void storageFailurePausesNewToolsUntilTheNextSuccessfulWrite() {
        var status = new JournalHealth.Monitor();
        var disk = status.observe(com.dwinovo.numen.api.store.Io.direct(error -> {}));
        disk.write(() -> { throw new com.dwinovo.numen.api.store.StoreException("test disk full"); });
        assertTrue(status.blocked());
        disk.write(() -> {});
        assertFalse(status.blocked());
    }
}
