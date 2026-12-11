package com.strata.api;

import com.dwinovo.numen.api.sdk.ApiFunction;
import com.dwinovo.numen.api.sdk.ApiRegistry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** The public help for crafting and digging, with the existing native functions still callable. */
public final class WorkLuaEntries {
    private static final Map<String, String> HELP_NAMES = Map.of(
            "numen.inv.craft", "numen.inv.make",
            "numen.work.dig", "strata.work.dig",
            "numen.work.mine", "strata.work.dig",
            "strata." + CraftingStationApi.GROUP, "numen.inv.make",
            "strata." + CraftingStationApi.GROUP + ".sites", "numen.inv.make",
            CraftingStationApi.OPEN, "numen.inv.make");
    private static final Pattern OLD_NAMES = Pattern.compile(
            "(?<![\\w.])(?:numen\\.inv\\.craft|numen\\.work\\.(?:dig|mine))(?!\\w|\\.\\w)");

    private WorkLuaEntries() {}

    public static String inventoryModule(String source) {
        return "local function strata_load_inventory(...)\n" + source + "\nend\n"
                + "local M = strata_load_inventory(...)\n" + Inventory.MAKE;
    }

    public static String helpName(String name) {
        return HELP_NAMES.getOrDefault(name, name);
    }

    public static List<ApiFunction> documentedFunctions(List<ApiFunction> functions) {
        return functions.stream().filter(fn -> !HELP_NAMES.containsKey(fn.fullName())).toList();
    }

    public static ApiRegistry.Group documentedGroup(ApiRegistry.Group group) {
        if (group == null) {
            return null;
        }
        List<ApiFunction> functions = documentedFunctions(group.functions());
        return functions.size() == group.functions().size() ? group
                : new ApiRegistry.Group(group.namespace(), group.name(), group.summary(), functions, group.hidden());
    }

    public static <T> Map<String, T> documentedLibrary(Map<String, T> functions) {
        var visible = new LinkedHashMap<>(functions);
        HELP_NAMES.keySet().forEach(visible::remove);
        return visible;
    }

    public static String references(String text) {
        if (text == null) {
            return null;
        }
        String examples = text.replace("numen.inv.craft(id)", "numen.inv.make({recipe = id})")
                .replace("numen.work.mine(cluster)", "strata.work.dig(cluster, {collect = true})");
        return OLD_NAMES.matcher(examples).replaceAll(match -> HELP_NAMES.get(match.group()));
    }

    private static final class Inventory {
        private static final String MAKE = load();

        private static String load() {
            try (var stream = WorkLuaEntries.class.getResourceAsStream("/strata/lua/inventory-making.lua")) {
                if (stream == null) {
                    throw new IllegalStateException("Strata inventory module is missing");
                }
                return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException ex) {
                throw new IllegalStateException("Could not read the Strata inventory module", ex);
            }
        }
    }
}
