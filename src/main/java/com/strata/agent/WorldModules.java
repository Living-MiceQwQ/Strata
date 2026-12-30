package com.strata.agent;

import com.dwinovo.numen.api.home.Home;
import com.dwinovo.numen.api.home.Homes;
import com.dwinovo.numen.api.library.*;
import com.dwinovo.numen.api.script.Modules;
import com.dwinovo.numen.api.store.JsonDoc;
import com.google.gson.JsonObject;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** The engine, documentation and accounting all use the same world library. Shared code is opt-in. */
public final class WorldModules {
    private WorldModules() {}
    private static final Map<Library, Library> worlds = new ConcurrentHashMap<>();
    private static final Map<UUID, Library> shared = new ConcurrentHashMap<>();
    private static final Map<Library, Origins> origins = new ConcurrentHashMap<>();
    private static final Map<UUID, Map<String, String>> sessions = new ConcurrentHashMap<>();

    public static Function<UUID, Library> scope(Homes homes, Function<UUID, Library> original) {
        return companion -> {
            Library owner = original.apply(companion);
            shared.put(companion, owner);
            return worlds.computeIfAbsent(owner, source -> {
                // Modules.KIND.apart() always has its own players/<owner UUID>/modules shelf.
                UUID id = UUID.fromString(source.mine().dir().getParent().getFileName().toString());
                return world(homes.worldOwner(id), source);
            });
        };
    }

    private static final class Origins {
        private final JsonDoc doc;
        private final JsonObject records;
        Origins(Home home) {
            doc = new JsonDoc(home.file("modules").resolve("strata-origin.json"), JsonDoc.Format.of(1), home.io());
            records = doc.read().orElseGet(JsonObject::new);
        }
        synchronized void set(String name, String value) {
            if (value == null) records.remove(name);
            else records.addProperty(name, value);
            doc.write(records.deepCopy());
        }
        synchronized String get(String name, String version) {
            var entry = records.get(name);
            if (entry == null || !entry.isJsonPrimitive()) return version;
            String value = entry.getAsString();
            return value.startsWith(version + " ") ? value : version;
        }
    }

    public static void record(UUID agent, String name, String code) {
        if (agent == null) return;
        Library library = shared.get(agent);
        Origins store = library == null ? null : origins.get(library);
        if (store != null) store.set(name, code == null ? null : Fingerprint.of(code)
                + " by " + agent.toString().substring(0, 8) + " " + java.time.Instant.now());
    }

    public static String describe(UUID agent, String name, String code) {
        if (agent == null) return null;
        Library library = shared.get(agent);
        Origins store = library == null ? null : origins.get(library);
        return store == null ? null : store.get(name, Fingerprint.of(code));
    }

    public static Library world(Home home, Library source) {
        origins.put(source, new Origins(home));
        var shelf = new Shelf(Modules.KIND, home);
        var switches = new Switches() {
            final JsonDoc doc = new JsonDoc(shelf.dir().resolve("disabled.json"), JsonDoc.Format.of(1), home.io());
            final JsonObject disabled = doc.read().orElseGet(JsonObject::new);
            public synchronized boolean enabled(String kind, EntryId id) {
                return source.enabled(id) && !disabled.has(id.toString());
            }
            public synchronized void set(String kind, EntryId id, boolean enabled) {
                if (enabled) {
                    if (disabled.remove(id.toString()) == null) return;
                } else disabled.addProperty(id.toString(), true);
                doc.write(disabled.deepCopy());
            }
        };
        return new Library(Modules.KIND, source.server(), shelf, switches, Provenance.Source.NONE);
    }

    public static Library shared(UUID id) {
        Modules.of(id);
        return Objects.requireNonNull(shared.get(id), "Shared library unavailable");
    }
    public static String temporary(UUID id, String name) {
        return id == null || name == null ? null : sessions.getOrDefault(id, Map.of()).get(name);
    }
    public static Set<String> names(UUID id) {
        return id == null ? Set.of() : sessions.getOrDefault(id, Map.of()).keySet();
    }
    public static void keep(UUID id, String name, String code) {
        sessions.computeIfAbsent(id, ignored -> new ConcurrentHashMap<>()).put(name, code);
    }
    public static String remove(UUID id, String name) {
        var map = id == null ? null : sessions.get(id);
        return map == null || name == null ? null : map.remove(name);
    }
    public static void forget(UUID id) { sessions.remove(id); }
    public static void reload() { worlds.values().forEach(lib -> lib.mine().reload()); }
    public static void clear() { sessions.clear(); origins.clear(); worlds.clear(); shared.clear(); }
}
