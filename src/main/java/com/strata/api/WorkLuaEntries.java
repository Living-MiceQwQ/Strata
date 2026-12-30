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
    private static final Map<String, String> HELP_NAMES = Map.ofEntries(
            Map.entry("strata.travel_state", "numen.move.cross"),
            Map.entry(com.strata.agent.PassiveWaits.PORTAL, "numen.move.cross"),
            Map.entry("numen.inv.craft", "numen.inv.make"),
            Map.entry("numen.work.dig", "strata.work.dig"),
            Map.entry("numen.work.mine", "strata.work.dig"),
            Map.entry("strata." + CraftingStationApi.GROUP, "numen.inv.make"),
            Map.entry("strata." + CraftingStationApi.GROUP + ".sites", "numen.inv.make"),
            Map.entry("strata.craft_state.capacity", "numen.inv.requirements"),
            Map.entry("strata.craft_state.spare", "numen.inv.requirements"),
            Map.entry("strata.craft_state.check", "numen.inv.smelt"),
            Map.entry("strata.craft_state.fuel", "numen.inv.smelt"),
            Map.entry("numen.recipes_source.read", "numen.inv.make"),
            Map.entry(CraftingStationApi.OPEN, "numen.inv.make"),
            Map.entry("strata.craft_state.destination","numen.inv.trade"));
    private static final Pattern OLD_NAMES = Pattern.compile(
            "(?<![\\w.])(?:numen\\.inv\\.craft|numen\\.work\\.(?:dig|mine))(?!\\w|\\.\\w)");

    private WorkLuaEntries() {}

    public static String inventoryModule(String source) {
        return "local function strata_load_inventory(...)\n" + source + "\nend\n"
                + "local M = strata_load_inventory(...)\n" + Inventory.MAKE;
    }

    public static String helpName(String name) {
        return name==null ? null : HELP_NAMES.getOrDefault(name, name);
    }

    public static List<ApiFunction> documentedFunctions(List<ApiFunction> functions) {
        return functions.stream().filter(fn -> fn.fullName().equals(helpName(fn.fullName()))).toList();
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
        visible.keySet().removeIf(name -> !name.equals(helpName(name)));
        return visible;
    }

    public static String references(String text) {
        if (text == null) {
            return null;
        }
        String examples = text.replace("numen.inv.craft(id)", "numen.inv.make({recipe = id})")
                .replace("numen.work.mine(cluster)", "strata.work.dig(cluster)");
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
