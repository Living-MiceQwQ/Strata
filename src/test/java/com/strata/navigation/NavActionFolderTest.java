package com.strata.navigation;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NavActionFolderTest {
    @Test
    void collapsesNonAdjacentSwitchesIgnoringDurabilityChanges() {
        var events = List.of(
                new NavActionFolder.SwitchEvent("iron_pickaxe", 1, 250, 250, "switched to iron_pickaxe"),
                new NavActionFolder.SwitchEvent("cobblestone", 0, 0, 0, "switched to cobblestone"),
                new NavActionFolder.SwitchEvent("iron_pickaxe", 1, 249, 250, "switched to iron_pickaxe"),
                new NavActionFolder.SwitchEvent("iron_pickaxe", 1, 190, 250, "switched to iron_pickaxe")
        );
        var folded = NavActionFolder.foldRawSwitches(events);
        assertEquals(List.of(
                "switched to iron_pickaxe (3 times, durability 250 to 190)",
                "switched to cobblestone"
        ), folded);
    }

    @Test
    void keepsDistinctEnchantedToolsSeparate() {
        var events = List.of(
                new NavActionFolder.SwitchEvent("iron_pickaxe", 10, 250, 250, "switched to pickaxe[eff]"),
                new NavActionFolder.SwitchEvent("iron_pickaxe", 20, 200, 250, "switched to pickaxe[silk]"),
                new NavActionFolder.SwitchEvent("iron_pickaxe", 10, 240, 250, "switched to pickaxe[eff]")
        );
        var folded = NavActionFolder.foldRawSwitches(events);
        assertEquals(List.of(
                "switched to pickaxe[eff] (2 times, durability 250 to 240)",
                "switched to pickaxe[silk]"
        ), folded);
    }
}
