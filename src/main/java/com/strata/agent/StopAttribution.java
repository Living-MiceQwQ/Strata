package com.strata.agent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks the true external origin of a stop request so task_finished / program_stopped
 * events do not misattribute MCP control or parent-agent stops as "the owner pressed Stop".
 */
public final class StopAttribution {
    public enum Origin {
        OWNER,
        MCP_CONTROL,
        PARENT_AGENT
    }

    public record Entry(Origin origin, String actor, long recordedMs) {}

    private static final String OWNER_PHRASE = "the owner pressed Stop";
    private static final long TTL_MS = 10_000L;
    private static final Map<UUID, Entry> RECENT = new ConcurrentHashMap<>();

    private StopAttribution() {}

    public static void record(UUID companion, Origin origin, String actor) {
        if (companion == null || origin == null) return;
        if (origin == Origin.OWNER) {
            RECENT.remove(companion);
            return;
        }
        RECENT.put(companion, new Entry(origin, actor == null ? "" : actor.strip(), System.currentTimeMillis()));
    }

    public static Entry peek(UUID companion) {
        if (companion == null) return null;
        Entry entry = RECENT.get(companion);
        if (entry == null) return null;
        if (System.currentTimeMillis() - entry.recordedMs() > TTL_MS) {
            RECENT.remove(companion, entry);
            return null;
        }
        return entry;
    }

    public static void clear(UUID companion) {
        if (companion != null) RECENT.remove(companion);
    }

    public static void clearAll() {
        RECENT.clear();
    }

    public static String rewrite(UUID companion, String text) {
        if (text == null || !text.contains(OWNER_PHRASE)) return text;
        Entry entry = peek(companion);
        if (entry == null || entry.origin() == Origin.OWNER) return text;
        String replacement = switch (entry.origin()) {
            case MCP_CONTROL -> "stopped via external control";
            case PARENT_AGENT -> entry.actor().isEmpty()
                    ? "stopped by parent agent"
                    : "stopped by parent agent " + entry.actor();
            case OWNER -> OWNER_PHRASE;
        };
        return text.replace(OWNER_PHRASE, replacement);
    }

    /** Pure helper for unit testing without wall-clock registry state. */
    public static String rewrite(Origin origin, String actor, String text) {
        if (text == null || !text.contains(OWNER_PHRASE) || origin == null || origin == Origin.OWNER) {
            return text;
        }
        String safeActor = actor == null ? "" : actor.strip();
        String replacement = switch (origin) {
            case MCP_CONTROL -> "stopped via external control";
            case PARENT_AGENT -> safeActor.isEmpty()
                    ? "stopped by parent agent"
                    : "stopped by parent agent " + safeActor;
            case OWNER -> OWNER_PHRASE;
        };
        return text.replace(OWNER_PHRASE, replacement);
    }
}
