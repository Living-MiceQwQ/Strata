package com.strata.agent;

import com.dwinovo.numen.script.ScriptCall;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.*;

/** Preserve Lua success and pcall semantics. Never echo arguments or claim a queued job completed. */
public final class ProgramSummary {
    private ProgramSummary() {}
    private static final Set<String> WRITES = Set.of("numen.module.save", "numen.module.delete", "numen.module.reset",
            "numen.mc.run", "strata.library.publish", "strata.library.session", "strata.creative.build", "strata.creative.shapes",
            "strata.creative.undo", "strata.subagent.spawn", "strata.subagent.hire", "strata.subagent.run",
            "strata.subagent.start", "strata.subagent.parallel", "strata.subagent.configure", "strata.subagent.pvp",
            "strata.subagent.dismiss",
            "numen.build.place", "numen.work.dig", "strata.work.dig", "strata.vex.attack");

    private static final Map<String, List<String>> LUA_ERRORS = new LinkedHashMap<>();

    public static synchronized void recordLuaError(String programId, String fn, String kind) {
        if (programId == null || programId.isBlank() || fn == null || fn.isBlank()) return;
        var list = LUA_ERRORS.computeIfAbsent(programId, ignored -> new ArrayList<>());
        if (list.size() < 64) {
            list.add(fn + "/" + (kind == null || kind.isBlank() ? "FAILED" : kind.toUpperCase(Locale.ROOT)));
        }
        if (LUA_ERRORS.size() > 128) LUA_ERRORS.remove(LUA_ERRORS.keySet().iterator().next());
    }

    private static synchronized List<String> consumeLuaErrors(String programId) {
        return programId == null ? List.of() : Objects.requireNonNullElse(LUA_ERRORS.remove(programId), List.of());
    }

    public static String add(String receipt, List<ScriptCall.Called> calls) {
        return add(null, receipt, calls);
    }

    public static String add(String programId, String receipt, List<ScriptCall.Called> calls) {
        var luaErrors = consumeLuaErrors(programId);
        if (calls.isEmpty() && luaErrors.isEmpty()) return receipt;
        var failures = new JsonObject();
        var accepted = new JsonObject();
        int failed = 0;
        for (var call : calls) {
            if (call.kind() != null) {
                failed++;
                count(failures, com.strata.api.WorkLuaEntries.helpName(call.function()) + "/" + call.kind());
            } else if (WRITES.contains(call.function())) count(accepted, com.strata.api.WorkLuaEntries.helpName(call.function()));
        }
        for (var entry : luaErrors) {
            failed++;
            count(failures, entry);
        }
        if (failed == 0 && accepted.size() == 0) return receipt;
        var result = JsonParser.parseString(receipt).getAsJsonObject();
        result.addProperty("calls", calls.size());
        result.addProperty("failed_calls", failed);
        if (failed != 0) result.add("call_errors", failures);
        if (accepted.size() != 0) result.add("accepted_writes", accepted);
        if (failed != 0 || !result.get("success").getAsBoolean()) {
            String detail = failed == 1 ? "1 failed API call" : failed + " failed API calls";
            if (accepted.size() != 0) detail += ". Accepted before exit (verify before retry): " + accepted;
            String message = result.get("message").getAsString();
            if (failed != 0 && result.get("success").getAsBoolean()) {
                result.addProperty("had_caught_errors", true);
                String tag = failed == 1 ? "ok_with_errors (1 caught failure)" : "ok_with_errors (" + failed + " caught failures)";
                if (message.startsWith("ok · ")) {
                    message = tag + " · " + message.substring("ok · ".length());
                } else {
                    message = "[" + tag + "] " + message;
                }
            }
            result.addProperty("message", message + "\n" + detail);
        }
        return result.toString();
    }
    private static void count(JsonObject map, String key) {
        map.addProperty(key, map.has(key) ? map.get(key).getAsInt() + 1 : 1);
    }
}
