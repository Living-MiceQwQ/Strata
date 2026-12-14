package com.strata.agent;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.inbox.EventQueue.Entry;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

/** Keeps a recoverable copy until a valid assistant reply is committed. Never requeues on a live retry. */
public final class InboxJournal implements EventQueue.Journal {
    private static final String SENT = "strata_pending/";
    private final EventQueue.Journal storage;
    private final LinkedHashMap<String, Entry> pending = new LinkedHashMap<>();
    private final Set<String> restored = new HashSet<>();

    public InboxJournal(EventQueue.Journal storage) {
        this.storage = storage == null ? EventQueue.Journal.NONE : storage;
    }

    @Override public List<Entry> load() {
        var result = new ArrayList<Entry>();
        var seen = new HashSet<String>();
        for (Entry e : storage.load()) {
            if (e.id() != null && !seen.add(e.id())) continue;
            if (e.type().startsWith(SENT)) {
                restored.add(e.id());
                e = typed(e, e.type().substring(SENT.length()));
            }
            result.add(e);
        }
        return result;
    }

    private static Entry typed(Entry e, String type) {
        return new Entry(type, e.text(), e.ts(), e.urgent(), null, e.id());
    }

    @Override public void save(List<Entry> queue) {
        if (pending.isEmpty() && restored.isEmpty()) {
            storage.save(queue);
            return;
        }
        var durable = new ArrayList<>(pending.values());
        for (Entry e : queue) durable.add(restored.contains(e.id()) ? typed(e, SENT + e.type()) : e);
        storage.save(durable);
    }

    public boolean blocked() {
        return storage instanceof JournalHealth health && health.strata$writeFailed();
    }

    public boolean pending(String id) {
        return pending.containsKey(id);
    }

    public void sent(List<Entry> batch, List<Entry> remaining) {
        if (batch.isEmpty()) return;
        for (Entry e : batch) {
            if (e.id() != null && InboxGuard.protectedEvent(e)) pending.put(e.id(), typed(e, SENT + e.type()));
        }
        save(remaining);
    }

    public boolean alreadyInjected(Entry e, String previous) {
        if (!restored.remove(e.id()) || previous == null) return false;
        String text = com.dwinovo.numen.api.agent.inbox.EventTypes.get(e.type()).toModel().apply(e.text());
        return text != null && !text.isBlank() && (previous.equals(text) || previous.endsWith("\n" + text)
                || previous.contains("\n" + text + "\n"));
    }

    public void acknowledge(List<Entry> queue) {
        if (pending.isEmpty()) return;
        pending.clear();
        save(queue);
    }
}
