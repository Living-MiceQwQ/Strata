package com.strata.agent;

import com.dwinovo.numen.api.script.Modules;
import com.dwinovo.numen.api.sdk.ApiRegistry;
import java.util.stream.Collectors;

public final class AbilityDocs {
    private AbilityDocs() {}

    public static Abilities of(Modules modules) {
        return modules == null ? null : Abilities.get(modules.companion());
    }

    public static ApiRegistry.Group filter(ApiRegistry.Group group, Modules modules) {
        var allowed = of(modules);
        if (allowed == null || group == null) return group;
        var functions = group.functions().stream().filter(fn -> allowed.available(fn.fullName())).toList();
        if (functions.isEmpty()) return null;
        String summary = group.summary();
        if (allowed.creative()) summary = "Available " + group.name() + " functions.";
        if (group.fullName().equals("numen.move")) summary = "Available movement for this body.";
        if (group.fullName().equals("strata.subagent")) {
            summary = allowed.canDirectDelegate()
                    ? "Spawn direct (run/start) or autonomous (tell/report) helpers."
                    : "Spawn autonomous helpers and coordinate with tell/report.";
        }
        return new ApiRegistry.Group(group.namespace(), group.name(), summary, functions, group.hidden());
    }

    public static com.dwinovo.numen.script.ScriptCatalog.ModuleSource creativeModules(Modules source) {
        return new com.dwinovo.numen.script.ScriptCatalog.ModuleSource() {
            private boolean include(String name) {
                return !name.startsWith("strata.") && (!name.startsWith("numen.") || name.equals("numen.shape"));
            }
            public String code(String name) { return include(name) ? source.code(name) : null; }
            public java.util.List<String> names() { return source.names().stream().filter(this::include).toList(); }
        };
    }

    public static String creativeIndex(Modules modules) {
        String api = ApiRegistry.groups().stream().filter(g -> !g.hidden()
                        && com.dwinovo.numen.api.plugin.ClientMods.offered(modules.companion(), g.namespace()))
                .map(g -> filter(com.strata.api.WorkLuaEntries.documentedGroup(g), modules))
                .filter(java.util.Objects::nonNull)
                .map(g -> g.fullName() + " — " + g.functions().stream().map(f -> f.name()).collect(Collectors.joining(", ")))
                .collect(Collectors.joining("\n"));
        return "<api>Call namespace.group.function from Lua. numen.api.help('numen.status') shows signatures. Exact help includes conditional functions. Check child status before dispatch. Module saves are world-local.\n"
                + api + "\n</api>";
    }
}
