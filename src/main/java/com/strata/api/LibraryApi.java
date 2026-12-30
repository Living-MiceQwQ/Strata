package com.strata.api;

import com.dwinovo.numen.api.library.*;
import com.dwinovo.numen.api.script.Modules;
import com.dwinovo.numen.api.sdk.*;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import com.dwinovo.numen.script.ScriptEngine;
import com.strata.agent.WorldModules;
import java.util.*;

public final class LibraryApi {
    private LibraryApi() {}
    public record Name(String name) {}
    public record Temporary(String name, String code) {}
    public record Version(String name, String scope, String version, String summary) {}
    private static ApiError bad(String message) { return new ApiError(ErrorKind.BAD_ARGUMENT, message, null); }
    private static EntryId id(String name) {
        if (Modules.problem(name) != null) throw bad("Expected namespace.group");
        return EntryId.parse(name.replace('.', ':'));
    }

    @Fn("List your shared and legacy modules across worlds. They are never auto-loaded. Inspect assumptions before copying.")
    public static List<Version> shared(ServerCall call) {
        Library lib = WorldModules.shared(call.companion());
        return lib.mine().items().stream().filter(item -> lib.enabled(item.id())).map(item -> {
            String text = item.text();
            return new Version(item.id().namespace() + "." + item.id().name(),
                    text.contains("\n-- strata-published ") ? "shared" : "legacy shared",
                    Fingerprint.of(text), Objects.toString(ScriptEngine.IN_USE.summary(text), ""));
        }).toList();
    }

    @Fn("Read shared source without installing it. Review coordinates, requirements and side effects before numen.module.save.")
    public static String read(ServerCall call, Name args) {
        var lib = WorldModules.shared(call.companion());
        var key = id(args.name());
        var item = lib.mine().get(key);
        if (item == null || !lib.enabled(key)) throw bad("No enabled shared module with this name.");
        return item.text();
    }

    @Fn("Only on explicit request, publish a reusable world module to this owner's cross-world library. Never overwrites. Returns version.")
    public static String publish(ServerCall call, Name args) {
        var key = id(args.name());
        var local = Modules.of(call.companion()).get(args.name());
        if (local == null || local.origin() != Modules.Origin.HERS || local.problem() != null
                || WorldModules.temporary(call.companion(), args.name()) != null)
            throw bad("Save a valid, non-built-in world module first.");
        var shared = WorldModules.shared(call.companion());
        if (shared.findAny(key) != null) throw bad("Shared name already in use. Save under a new name.");
        String code = local.code() + "\n-- strata-published " + call.companion() + " " + java.time.Instant.now() + "\n";
        Modules.at(shared).save(args.name(), code);
        return Fingerprint.of(code);
    }

    @Fn("Keep a new Lua module for this agent until disconnect. Start with a summary comment. Use in the next program. Delete with numen.module.delete.")
    public static String session(ServerCall call, Temporary args) {
        String name = args.name();
        id(name);
        if (Modules.of(call.companion()).get(name) != null || ApiRegistry.group(name) != null)
            throw bad("Choose a fresh module name.");
        String problem = ScriptEngine.IN_USE.checkModule(name, args.code(), ApiRegistry.catalog(Modules.factory()));
        if (problem != null || ScriptEngine.IN_USE.summary(args.code()) == null)
            throw bad(problem == null ? "Start with a summary comment." : problem);
        WorldModules.keep(call.companion(), name, args.code());
        return Fingerprint.of(args.code());
    }
}
