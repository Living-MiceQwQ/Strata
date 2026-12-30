package com.strata.agent;

import com.dwinovo.numen.api.agent.inbox.EventQueue.Entry;
import com.dwinovo.numen.api.agent.inbox.EventTypes;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Per companion. Operates after script watchers, before journal writes and model wakeups. */
public final class InboxGuard {
    public enum Change { ADDED, REPLACED, IGNORED, EVICTED }
    private static final Set<String> CRITICAL = Set.of("query", "compact", "clear", "goal", "task_finished",
            "death", "respawned", "removed", "dimension_change", "program_stopped", "permission", "permission_request", "strata_watch", "strata_delegate", "strata_pickup_request");
    private static final Set<String> BOUNDARY = Set.of("clear", "compact", "death", "respawned",
            "dimension_change", "removed", "program_stopped", "task_finished");
    private static final Pattern ATTRIBUTE = Pattern.compile(" ([a-z_]+)=\"([^\"]*)\"");
    private static final String ADVICE = "strata_route_advice";
    public static final boolean PROTECT = Boolean.parseBoolean(System.getProperty("strata.inbox.protect", "true"));
    private static final boolean AGGREGATE = Boolean.parseBoolean(System.getProperty("strata.inbox.aggregate", "true"));
    private final int capacity;
    private long suppressed;
    private final LinkedHashMap<Key, Window> windows = new LinkedHashMap<>(32, .75f, true);

    private record Key(String task, String reflex, String target) {}
    public record Window(long first, long last, long count) {}

    public InboxGuard(int capacity) {
        this.capacity = Math.max(1, capacity);
    }

    public record Scope(String task, long tick) {}
    private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();

    public static Scope scope() { return CURRENT.get(); }

    public static void during(Scope scope, Runnable delivery) {
        Scope previous = CURRENT.get();
        CURRENT.set(scope);
        try {
            delivery.run();
        } finally {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }

    public long suppressed() { return suppressed; }
    public List<Window> windows() { return List.copyOf(windows.values()); }

    public static String attribute(String text, String name) {
        int end = text.indexOf('>');
        if (end < 0) return "";
        Matcher m = ATTRIBUTE.matcher(text).region(0, end);
        while (m.find()) if (m.group(1).equals(name)) return m.group(2);
        return "";
    }

    private static boolean resolved(String kind, String text) {
        int start = text.indexOf('>') + 1;
        return switch (kind) {
            case "flee" -> text.startsWith("I pulled out of range of the mobs targeting me.", start)
                    || text.startsWith("broke off and ran", start)
                    || text.startsWith("ran from a fight I could not take", start);
            case "mlg" -> text.startsWith("broke a fall with ", start);
            case "mob_defense" -> text.startsWith("hit danger and handled it on instinct", start);
            case "breath" -> text.contains(" to swim up for a breath:") && !text.contains("no opening");
            default -> false;
        };
    }

    public static boolean protectedEvent(Entry entry) {
        if (!PROTECT) return false;
        return entry.urgent() || CRITICAL.contains(entry.type()) || entry.type().equals("reflex")
                || entry.type().startsWith("permission_") || EventTypes.get(entry.type()).fromOwner();
    }

    private static String low(String a, String b) {
        if (a.isEmpty()) return b;
        if (b.isEmpty()) return a;
        try {
            return Float.parseFloat(a.split("/")[0]) < Float.parseFloat(b.split("/")[0]) ? a : b;
        } catch (NumberFormatException malformed) {
            return b;
        }
    }

    private static String mergeHurt(String previous, String latest) {
        String min = low(attribute(previous, "min_hp"), attribute(previous, "hp"));
        min = low(min, attribute(latest, "hp"));
        if (min.matches("[0-9.]+/[0-9.]+") && latest.startsWith("<event ")) {
            return "<event min_hp=\"" + min + "\" " + latest.substring(7);
        }
        return latest;
    }

    private static boolean sameIncident(Entry a, Entry b) {
        if (!a.type().equals(b.type()) || a.urgent() != b.urgent()) return false;
        if (!attribute(a.text(), "task_id").equals(attribute(b.text(), "task_id"))) return false;
        return switch (a.type()) {
            case "companion_hurt" -> !a.urgent();
            case ADVICE -> attribute(a.text(), "kind_of_advice").equals(attribute(b.text(), "kind_of_advice"));
            case "reflex" -> {
                String kind = attribute(a.text(), "reflex");
                yield Set.of("gear_replacement", "breath", "flee", "mlg", "mob_defense").contains(kind)
                        && kind.equals(attribute(b.text(), "reflex"))
                        && attribute(a.text(), "target").equals(attribute(b.text(), "target"))
                        && a.text().substring(a.text().indexOf('>') + 1)
                                .equals(b.text().substring(b.text().indexOf('>') + 1));
            }
            default -> false;
        };
    }

    private static boolean refresh(List<Entry> queue, Entry event) {
        String type = event.type();
        boolean ended = type.equals("task_finished");
        boolean reset = Set.of("death", "respawned", "dimension_change", "removed", "program_stopped").contains(type);
        if (!ended && !reset && !type.equals("reflex") && !type.equals("companion_hurt") && !type.equals(ADVICE)) return false;
        for (int i = queue.size() - 1; i >= 0; i--) {
            Entry prior = queue.get(i);
            if (prior.type().equals("compact") || prior.type().equals("clear")) break;
            if (ended || reset) {
                if (prior.type().equals(ADVICE) && (reset ||
                        attribute(event.text(), "id").equals(attribute(prior.text(), "task_id")))) queue.remove(i);
                continue;
            }
            if (BOUNDARY.contains(prior.type())) break;
            if (sameIncident(prior, event)) {
                String text = type.equals("companion_hurt") ? mergeHurt(prior.text(), event.text()) : event.text();
                queue.set(i, new Entry(type, text, prior.ts(), prior.urgent(), event.result(), prior.id()));
                return true;
            }
        }
        return false;
    }

    public Change offer(List<Entry> queue, Entry event) {
        return offer(queue, event, "", event.ts() / 50, null);
    }

    public Change offer(List<Entry> queue, Entry event, String task, long tick) {
        return offer(queue, event, task, tick, null);
    }

    public Change offer(List<Entry> queue, Entry event, String task, long tick, Supplier<String> freshId) {
        String type = event.type();
        String text = event.text();
        if (text == null || text.isBlank()) return Change.IGNORED;
        String id = event.id();
        if (id != null && queue.stream().anyMatch(e -> id.equals(e.id()))) return Change.IGNORED;
        if (BOUNDARY.contains(type)) windows.clear();
        if (AGGREGATE && type.equals("reflex") && !event.urgent()) {
            String kind = attribute(text, "reflex");
            if (resolved(kind, text)) {
                Key key = new Key(task.isEmpty() ? attribute(text, "task_id") : task, kind, attribute(text, "target"));
                Window old = windows.get(key);
                long now = tick;
                windows.put(key, old == null || now < old.last || now - old.last >= 40
                        ? new Window(now, now, 1) : new Window(old.first, now, old.count + 1));
                if (windows.size() > 32) windows.remove(windows.keySet().iterator().next());
                suppressed++;
                return Change.IGNORED;
            }
        }
        if (AGGREGATE && refresh(queue, event)) return Change.REPLACED;
        if (event.id() == null && freshId != null) {
            event = new Entry(type, text, event.ts(), event.urgent(), event.result(), freshId.get());
        }
        queue.add(event);
        if (protectedEvent(event) || queue.size() <= capacity) return Change.ADDED;
        int ordinary = 0;
        for (int i = queue.size() - 1; i >= 0; --i) {
            if (!protectedEvent(queue.get(i)) && ++ordinary > capacity) {
                queue.remove(i);
                return Change.EVICTED;
            }
        }
        return Change.ADDED;
    }
}
