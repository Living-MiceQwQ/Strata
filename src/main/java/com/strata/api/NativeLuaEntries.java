package com.strata.api;

import com.dwinovo.numen.api.sdk.ApiFunction;
import com.dwinovo.numen.api.sdk.ApiRegistry;
import com.dwinovo.numen.api.sdk.Job;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import com.strata.mixin.NumenApiFunctionAccess;
import com.strata.mixin.NumenApiRegistryAccess;
import com.strata.survival.SurvivalPlans;

import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** The retired Lua names and the private path to Numen jobs for unmatched objectives. */
public final class NativeLuaEntries {

    private static final Map<String, String> REPLACEMENTS = Map.of(
            "numen.fight.attack", "strata.vex.attack",
            "numen.move.follow", "strata.vex.follow",
            "numen.move.away", "strata.vex.retreat");
    private static final Set<String> REMOVED_ENTRIES = Set.of(
            "numen.fight.clear", "strata.vex.clear",
            "strata.vex.travel", "strata.vex.explore", "strata.vex.mine", "strata.vex.harvest",
            "strata.vex.patrol", "strata.vex.wander", "strata.vex.upkeep", "strata.vex.skirmish", "strata.vex.status",
            "strata.survival.begin", "strata.survival.mark", "strata.survival.status");
    private static final Pattern RETIRED_REFERENCE = Pattern.compile("(?<![\\w.])(?:"
            + String.join("|", REPLACEMENTS.keySet().stream().map(Pattern::quote).toList()) + ")(?!\\w|\\.\\w)");
    private static final Pattern FOLLOW_PROMPT = Pattern.compile(
            "A standing job\\s+\\(numen\\.move\\.follow without seconds\\) has no end, so the program goes on\\s+past it\\.");

    private NativeLuaEntries() {}

    public static boolean retired(String name) {
        return REPLACEMENTS.containsKey(name) || REMOVED_ENTRIES.contains(name)
                || name.equals("strata.survival.run") && !SurvivalPlans.enabled();
    }

    public static ApiRegistry.Group exposed(ApiRegistry.Group group) {
        if (group == null) {
            return null;
        }
        if (group.namespace().equals("strata") && (group.name().equals("survival_state")
                || group.name().equals(CraftingStationApi.GROUP))) {
            return new ApiRegistry.Group(group.namespace(), group.name(), group.summary(), group.functions(), true);
        }
        if (!group.namespace().equals("numen")) {
            return group;
        }
        var functions = group.functions().stream().filter(fn -> !retired(fn.fullName())).toList();
        if (functions.isEmpty()) {
            return null;
        }
        String summary = switch (group.name()) {
            case "move" -> group.summary().replace(" `away` and `follow` go on foot.", "");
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

    public static String updatePrompt(String text) {
        return text == null ? null : updateModelReferences(FOLLOW_PROMPT.matcher(text)
                .replaceAll("Following defaults to 60 seconds."));
    }

    public static String updateModelReferences(String text) {
        return WorkLuaEntries.references(updateReferences(text));
    }

    public static String resumeCall(String code) {
        int paren = code.indexOf('(');
        if (paren < 0) {
            return code;
        }
        String name = code.substring(0, paren);
        String call = code.substring(paren);
        // Numen persists the accepted job as a serialized function call. Migrate obsolete
        // argument shapes only while replaying that record.
        return switch (name) {
            case "strata.vex.travel" -> """
                    local function resume(destination, distance)
                      if distance and distance > 0 then return numen.move.walk(destination, distance) end
                      return numen.move.walk(destination)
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
            case "strata.vex.mine" -> resumeStrataMine(call);
            default -> retired(name) && !REPLACEMENTS.containsKey(name)
                    ? "raise('no_function', 'This task was retired: " + name + "')"
                    : REPLACEMENTS.getOrDefault(name, name) + call;
        };
    }

    private static String resumeStrataMine(String call) {
        // Older cuboid orders stored two corners. Bound each expanded native call so its
        // serialized argument list still fits in the NBT string used by TaskPersistence.
        return """
                local function resume(blocks, corner, opts)
                  if corner and corner.x == nil then opts, corner = corner, nil end
                  local count = opts and opts.count
                  if not corner then return numen.work.dig(blocks, {count = count}) end
                  local x1, x2 = math.floor(math.min(blocks.x, corner.x)), math.floor(math.max(blocks.x, corner.x))
                  local y1, y2 = math.floor(math.min(blocks.y, corner.y)), math.floor(math.max(blocks.y, corner.y))
                  local z1, z2 = math.floor(math.min(blocks.z, corner.z)), math.floor(math.max(blocks.z, corner.z))
                  local size = (x2 - x1 + 1) * (y2 - y1 + 1) * (z2 - z1 + 1)
                  local remaining = count and math.max(1, math.min(count, 256)) or nil
                  if count and count >= size and not opts.track_drops then remaining = nil end
                  local cells = {}
                  local function dig_batch()
                    local ok, result = pcall(numen.work.dig, cells, {count = remaining})
                    if not ok and result.kind ~= 'not_found' then error(result, 0) end
                    if ok and remaining then remaining = remaining - result.dug end
                    cells = {}
                  end
                  for x = x1, x2 do
                    for y = y1, y2 do
                      for z = z1, z2 do
                        cells[#cells + 1] = {x = x, y = y, z = z}
                        if #cells == 1024 then
                          dig_batch()
                          if remaining and remaining <= 0 then return end
                        end
                      end
                    end
                  end
                  if #cells > 0 then dig_batch() end
                end
                resume""" + call;
    }

    public static String projectModule(String name, String source) {
        if (source == null || name.equals("strata.survival") && !SurvivalPlans.enabled()) {
            return null;
        }
        if (name.equals("numen.inv")) {
            return WorkLuaEntries.inventoryModule(source);
        }
        // Apply the same removal if a world has a previously customized module.
        String mask = switch (name) {
            case "numen.fight" -> "strata_exports.clear = nil";
            case "strata.vex" -> """
                    strata_exports.clear = nil
                    strata_exports.travel, strata_exports.explore, strata_exports.mine, strata_exports.harvest = nil
                    strata_exports.patrol, strata_exports.wander, strata_exports.upkeep = nil
                    strata_exports.skirmish, strata_exports.status = nil
                    """;
            case "strata.survival" -> "strata_exports.begin, strata_exports.mark, strata_exports.status = nil";
            default -> null;
        };
        if (mask == null) {
            return source;
        }
        // An older world-local copy may still use the former milestone calls.
        if (name.equals("strata.survival")) {
            source = source.replace("strata.survival.begin()", "strata.survival_state.mark(\"collect\")")
                    .replace("strata.survival.mark", "strata.survival_state.mark");
        }
        return "local function strata_load_module(...)\n" + updateReferences(source)
                + "\nend\nlocal strata_exports = strata_load_module(...)\n"
                + "if type(strata_exports) == 'table' then " + mask + " end\n"
                + "return strata_exports\n";
    }

    static Job<?> run(String name, ServerCall call, Map<String, Object> arguments) {
        int dot = name.lastIndexOf('.');
        ApiRegistry.Group group;
        synchronized (ApiRegistry.class) {
            group = NumenApiRegistryAccess.strata$groups().get(name.substring(0, dot));
        }
        ApiFunction fn = group == null ? null : group.function(name.substring(dot + 1));
        if (fn == null || !REPLACEMENTS.containsKey(name)) {
            throw new IllegalStateException("Missing Numen job for " + name);
        }
        try {
            return (Job<?>) ((NumenApiFunctionAccess) (Object) fn).strata$invoke(call, fn.decode(arguments));
        } catch (IllegalArgumentException | ApiFunction.BadArgument bad) {
            throw new ApiError(ErrorKind.BAD_ARGUMENT, bad.getMessage(), null);
        }
    }
}
