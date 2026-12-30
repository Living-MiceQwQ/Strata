package com.strata.agent;

import org.junit.jupiter.api.Test;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class McCleanupPolicyTest {

    @Test
    void allowsUnambiguousEmptyCleanupCommands() {
        assertTrue(McCleanupPolicy.isEmptyCleanupNoOp(
                "clear Gladiator_1",
                List.of("No items were found on player Gladiator_1")));
        assertTrue(McCleanupPolicy.isEmptyCleanupNoOp(
                "/minecraft:clear @a",
                List.of("No player was found")));
        assertTrue(McCleanupPolicy.isEmptyCleanupNoOp(
                "effect clear Gladiator_1",
                List.of("Target has no effects to remove")));
        assertTrue(McCleanupPolicy.isEmptyCleanupNoOp(
                "effect clear Gladiator_1 speed",
                List.of("Target doesn't have the requested effect")));
        assertTrue(McCleanupPolicy.isEmptyCleanupNoOp(
                "kill @e[type=minecraft:item]",
                List.of("No entity was found")));
        assertTrue(McCleanupPolicy.isEmptyCleanupNoOp(
                "kill @e[type=experience_orb]",
                List.of("No entity was found")));
        assertTrue(McCleanupPolicy.isEmptyCleanupNoOp(
                "fill 0 64 0 5 64 5 air",
                List.of("No blocks were filled")));
        assertTrue(McCleanupPolicy.isEmptyCleanupNoOp(
                "clone 0 64 0 1 64 1 5 64 5",
                List.of("No blocks were cloned")));
        assertTrue(McCleanupPolicy.isEmptyCleanupNoOp(
                "tag Gladiator_1 remove arena",
                List.of("Target does not have this tag")));
        assertTrue(McCleanupPolicy.isEmptyCleanupNoOp(
                "team empty red",
                List.of("Nothing changed. That team is already empty")));
    }

    @Test
    void stillThrowsForTyposAndRealFailures() {
        assertFalse(McCleanupPolicy.isEmptyCleanupNoOp(
                "kill TypoName",
                List.of("No entity was found")));
        assertFalse(McCleanupPolicy.isEmptyCleanupNoOp(
                "clear TypoName",
                List.of("No player was found")));
        assertFalse(McCleanupPolicy.isEmptyCleanupNoOp(
                "effect give Gladiator_1 strength",
                List.of("Unable to apply this effect")));
        assertFalse(McCleanupPolicy.isEmptyCleanupNoOp(
                "setblock 0 64 0 stone",
                List.of("Could not set the block")));
        assertFalse(McCleanupPolicy.isEmptyCleanupNoOp(
                "tp TypoName 0 64 0",
                List.of("No entity was found")));
        assertFalse(McCleanupPolicy.isEmptyCleanupNoOp(
                "fill 0 64 0 100 100 100 stone",
                List.of("Too many blocks in the specified area")));
    }
}
