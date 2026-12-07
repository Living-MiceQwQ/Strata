package com.strata.api;

import com.dwinovo.numen.api.sdk.ApiFunction;
import com.dwinovo.numen.api.sdk.ApiRegistry;
import com.dwinovo.numen.api.sdk.Job;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import com.strata.mixin.NumenApiFunctionAccess;
import com.strata.mixin.NumenApiRegistryAccess;

import java.util.Map;
import java.util.regex.Pattern;

/** The retired Lua names and the private path to Numen jobs for unmatched objectives. */
public final class NativeLuaEntries {

    private static final Map<String, String> REPLACEMENTS = Map.of(
            "numen.fight.attack", "strata.vex.attack",
            "numen.fight.clear", "strata.vex.clear",
            "numen.move.walk", "strata.vex.travel",
            "numen.move.follow", "strata.vex.follow",
            "numen.move.away", "strata.vex.retreat",
            "numen.move.explore", "strata.vex.explore",
            "numen.work.dig", "strata.vex.mine",
            "numen.work.mine", "strata.vex.harvest");
    private static final Pattern RETIRED_REFERENCE = Pattern.compile("(?<![\\w.])(?:"
            + String.join("|", REPLACEMENTS.keySet().stream().map(Pattern::quote).toList()) + ")(?!\\w|\\.\\w)");

    private NativeLuaEntries() {}

    public static boolean retired(String name) {
        return REPLACEMENTS.containsKey(name);
    }

    public static ApiRegistry.Group exposed(ApiRegistry.Group group) {
        if (group == null || !group.namespace().equals("numen")) {
            return group;
        }
        var functions = group.functions().stream().filter(fn -> !retired(fn.fullName())).toList();
        if (functions.isEmpty()) {
            return null;
        }
        String summary = switch (group.name()) {
            case "move" -> "Creative flight and standalone elytra gliding. Use strata.vex for ground movement, following and retreat.";
            case "work" -> "Fishing and picking up specific drops. Use strata.vex for mining and harvesting.";
            case "gear" -> "Hold, wear or remove a specific item.";
            default -> group.summary();
        };
        return functions.size() == group.functions().size() && summary.equals(group.summary()) ? group
                : new ApiRegistry.Group(group.namespace(), group.name(), summary, functions, group.hidden());
    }

    public static String updateReferences(String text) {
        if (text == null) {
            return null;
        }
        return RETIRED_REFERENCE.matcher(text).replaceAll(match -> REPLACEMENTS.get(match.group()));
    }

    public static String resumeCall(String code) {
        int paren = code.indexOf('(');
        if (paren < 0) {
            return code;
        }
        String name = code.substring(0, paren);
        String replacement = REPLACEMENTS.get(name);
        if (replacement == null) {
            return code;
        }
        String call = code.substring(paren);
        // Numen persists one serialized function call. Normalize its legacy argument
        // shapes only during server-side task restoration.
        return switch (name) {
            case "numen.move.walk" -> """
                    local function resume(destination, distance)
                      return strata.vex.travel(destination, distance or 0)
                    end
                    resume""" + call;
            case "numen.move.follow" -> """
                    local function resume(target, opts)
                      if type(target) == 'table' and not target.id and not opts then
                        opts, target = target, nil
                      end
                      opts = opts or {}
                      return strata.vex.follow(target or 'owner', opts.seconds or 60, {distance = opts.distance})
                    end
                    resume""" + call;
            case "numen.work.dig" -> """
                    local function resume(...)
                      local cells = {...}
                      local last = cells[#cells]
                      local count = type(last) == 'table' and last.count or nil
                      if count ~= nil then cells[#cells] = nil end
                      return strata.vex.mine(cells, {count = count, track_drops = true})
                    end
                    resume""" + call;
            default -> replacement + call;
        };
    }

    public static String projectModule(String name, String source) {
        if (source == null) {
            return null;
        }
        // The stock modules still come from Numen's library. Mask the retired exports even
        // when an existing world's copy has been customized, and migrate surviving calls.
        String export = switch (name) {
            case "numen.fight" -> "clear";
            case "numen.move" -> "explore";
            case "numen.work" -> "mine";
            default -> null;
        };
        if (export != null) {
            return "local function strata_load_module(...)\n" + updateReferences(source)
                    + "\nend\nlocal strata_exports = strata_load_module(...)\n"
                    + "if type(strata_exports) == 'table' then strata_exports." + export + " = nil end\n"
                    + "return strata_exports\n";
        }
        return name.equals("numen.inv") ? updateReferences(source) : source;
    }

    static Job<?> run(String name, ServerCall call, Map<String, Object> arguments) {
        int dot = name.lastIndexOf('.');
        ApiRegistry.Group group;
        synchronized (ApiRegistry.class) {
            group = NumenApiRegistryAccess.strata$groups().get(name.substring(0, dot));
        }
        ApiFunction fn = group == null ? null : group.function(name.substring(dot + 1));
        if (fn == null || !retired(name)) {
            throw new IllegalStateException("Missing Numen job for " + name);
        }
        try {
            return (Job<?>) ((NumenApiFunctionAccess) (Object) fn).strata$invoke(call, fn.decode(arguments));
        } catch (IllegalArgumentException | ApiFunction.BadArgument bad) {
            throw new ApiError(ErrorKind.BAD_ARGUMENT, bad.getMessage(), null);
        }
    }
}
