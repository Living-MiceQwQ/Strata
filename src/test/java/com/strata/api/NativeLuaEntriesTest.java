package com.strata.api;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NativeLuaEntriesTest {
    @Test void survivalTravelIsTheOnlyPublicTripAndMigratesOldScripts() {
        for (String name : new String[]{"numen.move.walk", "numen.move.glide"}) {
            assertTrue(NativeLuaEntries.retired(name));
            assertFalse(InFlight.supports(name));
            assertEquals("strata.move.travel(p)", NativeLuaEntries.resumeCall(name+"(p)"));
            assertEquals("return strata.move.travel(p)", NativeLuaEntries.projectModule("numen.work","return "+name+"(p)"));
            assertEquals(name+"_other(p)", NativeLuaEntries.updateReferences(name+"_other(p)"));
        }
    }

    @Test void everyRecommendedBackgroundJobHasOneSupportedDispatcherEntry() {
        var names = InFlight.publicJobs().split(", ");
        org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of("strata.move.travel", "strata.work.dig",
                "numen.build.place", "strata.vex.attack"), java.util.List.of(names));
        for (var name : names)
            org.junit.jupiter.api.Assertions.assertTrue(InFlight.supports(name.equals("strata.work.dig") ? "numen.work.dig" : name));
        org.junit.jupiter.api.Assertions.assertFalse(InFlight.supports("numen.inv.make"));
    }

    @Test
    void portalOperationPreservesCustomExports() {
        String original = "local M={}\nfunction M.explore() end\nreturn M\n";
        String added = NativeLuaEntries.projectModule("numen.move", original);
        assertTrue(added.contains("function M.cross("));
        assertTrue(added.contains("function M.explore()"));
        assertTrue(added.contains("now.dimension ~= expected"));
        assertEquals(added,NativeLuaEntries.projectModule("numen.move",added));
        String customized = "local M={}\nfunction M.cross() return false end\nreturn M";
        assertEquals(customized,NativeLuaEntries.projectModule("numen.move",customized));
    }

    @Test
    void migratingHintsDoesNotChangeOtherNames() {
        String text = "strata.move.travel(p) numen.work.dig(b) numen.move.away(t, 4) numen.move.away_other(t)";
        assertEquals("strata.move.travel(p) numen.work.dig(b) strata.vex.retreat(t, 4) numen.move.away_other(t)",
                NativeLuaEntries.updateReferences(text));
    }

    @Test
    void restoredNativeCallsAndModulesPassThrough() {
        String walk = "strata.move.travel({x = 10, y = 64, z = -3})";
        String dig = "numen.work.dig({x = 5, y = 64, z = 1}, {count = 1})";
        assertEquals(walk, NativeLuaEntries.resumeCall(walk));
        assertEquals(dig, NativeLuaEntries.resumeCall(dig));
        assertEquals(walk, NativeLuaEntries.projectModule("numen.move", walk));
        assertEquals(dig, NativeLuaEntries.projectModule("numen.work", dig));
        for (String name : new String[] {"strata.move.travel", "numen.move.explore", "numen.work.dig", "numen.work.mine"}) {
            assertFalse(NativeLuaEntries.retired(name));
        }
    }

    @Test
    void unifiedWorkHelpKeepsLegacyCallsAndRecipeSyntax() {
        String craft = "numen.inv.craft(id)";
        String mine = "numen.work.mine(cluster)";
        String notes = craft + " or numen.inv.craftable(). To collect drops call " + mine + ".";
        assertEquals("numen.inv.make({recipe = id}) or numen.inv.craftable(). To collect drops call "
                + "strata.work.dig(cluster).", NativeLuaEntries.updateModelReferences(notes));
        assertEquals(notes, NativeLuaEntries.updateReferences(notes));
        assertEquals(craft, NativeLuaEntries.resumeCall(craft));
        assertEquals(mine, NativeLuaEntries.resumeCall(mine));
        assertEquals("numen.inv.make", WorkLuaEntries.helpName("numen.inv.craft"));
        assertEquals("strata.work.dig", WorkLuaEntries.helpName("numen.work.dig"));
    }

    @Test
    void clearingIsHiddenInBothModulesWhileExplicitAttackRemains() {
        assertTrue(NativeLuaEntries.retired("numen.fight.clear"));
        assertTrue(NativeLuaEntries.retired("strata.vex.clear"));
        assertFalse(NativeLuaEntries.retired("strata.vex.attack"));
        for (String module : new String[] {"numen.fight", "strata.vex"}) {
            assertTrue(NativeLuaEntries.projectModule(module, "return {}").contains("strata_exports.clear = nil"));
        }
    }

    @Test
    void consolidatedEntriesCannotBeRestoredBySavedCallsOrOldModuleExports() {
        String oldVex = NativeLuaEntries.projectModule("strata.vex", "return {}");
        for (String entry : new String[] {"patrol", "wander", "upkeep", "skirmish", "status"}) {
            String name = "strata.vex." + entry;
            assertTrue(NativeLuaEntries.retired(name));
            assertTrue(NativeLuaEntries.resumeCall(name + "()").startsWith("raise('no_function'"));
            assertTrue(oldVex.contains("strata_exports." + entry));
        }
        for (String entry : new String[] {"begin", "mark", "status"}) {
            assertTrue(NativeLuaEntries.retired("strata.survival." + entry));
        }
        assertFalse(NativeLuaEntries.retired("strata.vex.follow"));
        assertFalse(NativeLuaEntries.retired("strata.vex.retreat"));
    }

    @Test
    void modelPromptDescribesTimedFollowing() {
        String prompt = """
                A standing job
                  (numen.move.follow without seconds) has no end, so the program goes on
                  past it. Try numen.move.follow.
                """;
        assertEquals("Following defaults to 60 seconds. Try strata.vex.follow.\n", NativeLuaEntries.updatePrompt(prompt));
    }

    @Test
    void modelPromptFixesStaleExamplesAndContradictorySwimText() {
        String raw = "numen.scan.blocks(\"iron_ore\", \"deepslate_iron_ore\") "
                + "在水里不动手时浮在水面上不往下沉;整个人已经在水下时不会自己浮上来 "
                + "自动应对身边的危险。;";
        String updated = NativeLuaEntries.updatePrompt(raw);
        assertTrue(updated.contains("numen.scan.blocks({\"iron_ore\", \"deepslate_iron_ore\"})"));
        assertTrue(updated.contains("潜水换气由独立的换气本能负责"));
        assertFalse(updated.contains("。;"));
        assertEquals("numen.inv.make", WorkLuaEntries.helpName("numen.recipes_source.read"));
    }

    @Test
    void savedStrataTravelUsesNativeArrival() {
        String args = "({x = 10, y = 64, z = -3}, 0)";
        String replay = NativeLuaEntries.resumeCall("strata.vex.travel" + args);
        assertTrue(replay.contains("return strata.move.travel(destination)"));
        assertTrue(replay.endsWith("resume" + args));
        assertTrue(NativeLuaEntries.retired("strata.vex.travel"));
    }

    @Test
    void savedStrataCuboidUsesNativeDig() {
        String args = "({x = 6, y = 64, z = 1}, {x = 5, y = 64, z = 1}, {count = 1})";
        String replay = NativeLuaEntries.resumeCall("strata.vex.mine" + args);
        assertTrue(replay.contains("pcall(numen.work.dig, cells, {count = remaining})"));
        assertTrue(replay.endsWith("resume" + args));
        assertTrue(NativeLuaEntries.retired("strata.vex.mine"));
    }
}
