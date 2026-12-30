package com.strata.tactics;

import org.junit.jupiter.api.Test;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PlayerCombatTest {
    private static final UUID OWNER_A = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID OWNER_B = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID BOT_A1 = UUID.fromString("00000000-0000-0000-0000-000000000011");
    private static final UUID BOT_A2 = UUID.fromString("00000000-0000-0000-0000-000000000012");
    private static final UUID BOT_B1 = UUID.fromString("00000000-0000-0000-0000-000000000021");

    @Test void savedTierBelongsToOneBodyInOneWorld() {
        var world = new CombatPolicy();
        assertTrue(world.set(BOT_A1, PlayerCombat.Tier.ANY_PLAYER, id -> null));
        var ops = com.mojang.serialization.JsonOps.INSTANCE;
        var data = CombatPolicy.CODEC.encodeStart(ops, world).getOrThrow();
        var restored = CombatPolicy.CODEC.parse(ops, data).getOrThrow();
        assertEquals(PlayerCombat.Tier.ANY_PLAYER, restored.tier(BOT_A1));
        assertEquals(PlayerCombat.Tier.NO_PLAYERS, restored.tier(BOT_A2));
        assertEquals(PlayerCombat.Tier.NO_PLAYERS, new CombatPolicy().tier(BOT_A1));
    }

    @Test void linkedDescendantsCannotExceedParentOrRegainAnOldGrant() {
        var policy = new CombatPolicy();
        var parents = new java.util.HashMap<UUID, UUID>();
        parents.put(BOT_A2, BOT_A1);
        UUID grandchild = UUID.randomUUID();
        parents.put(grandchild, BOT_A2);
        assertFalse(policy.set(BOT_A2, PlayerCombat.Tier.OTHER_PLAYERS, parents::get));
        assertTrue(policy.set(BOT_A1, PlayerCombat.Tier.ANY_PLAYER, parents::get));
        assertEquals(PlayerCombat.Tier.NO_PLAYERS, policy.tier(BOT_A2));
        assertTrue(policy.set(BOT_A2, PlayerCombat.Tier.ANY_PLAYER, parents::get));
        assertTrue(policy.set(grandchild, PlayerCombat.Tier.ANY_PLAYER, parents::get));
        assertTrue(policy.set(BOT_A1, PlayerCombat.Tier.OTHER_PLAYERS, parents::get));
        assertEquals(PlayerCombat.Tier.OTHER_PLAYERS, policy.tier(BOT_A2));
        assertFalse(policy.set(BOT_A2, PlayerCombat.Tier.ANY_PLAYER, parents::get));
        assertTrue(policy.set(BOT_A1, PlayerCombat.Tier.ANY_PLAYER, parents::get));
        assertEquals(PlayerCombat.Tier.OTHER_PLAYERS, policy.tier(grandchild));
        assertTrue(policy.set(BOT_A2, PlayerCombat.Tier.NO_PLAYERS, parents::get));
        assertEquals(PlayerCombat.Tier.NO_PLAYERS, policy.tier(grandchild));
    }

    @Test
    void tierParseAliases() {
        assertEquals(PlayerCombat.Tier.NO_PLAYERS, PlayerCombat.Tier.parse("no_players"));
        assertEquals(PlayerCombat.Tier.NO_PLAYERS, PlayerCombat.Tier.parse("a"));
        assertEquals(PlayerCombat.Tier.OTHER_PLAYERS, PlayerCombat.Tier.parse("other_players"));
        assertEquals(PlayerCombat.Tier.OTHER_PLAYERS, PlayerCombat.Tier.parse("B"));
        assertEquals(PlayerCombat.Tier.ANY_PLAYER, PlayerCombat.Tier.parse("any_player"));
        assertEquals(PlayerCombat.Tier.ANY_PLAYER, PlayerCombat.Tier.parse("c"));
        assertNull(PlayerCombat.Tier.parse("invalid"));
    }

    @Test
    void noPlayersDeniesAllTargets() {
        assertNotNull(PlayerCombat.evaluateTier(BOT_A1, OWNER_A, OWNER_B, OWNER_B, false, true, true,
                PlayerCombat.Tier.NO_PLAYERS));
        assertNotNull(PlayerCombat.evaluateTier(BOT_A1, OWNER_A, BOT_B1, OWNER_B, false, true, true,
                PlayerCombat.Tier.NO_PLAYERS));
        assertNotNull(PlayerCombat.evaluateTier(BOT_A1, OWNER_A, OWNER_A, OWNER_A, false, true, true,
                PlayerCombat.Tier.NO_PLAYERS));
    }

    @Test
    void otherPlayersProtectsOwnerAndSameOwnerAgentsOnly() {
        // Owner and same-owner agent denied
        assertNotNull(PlayerCombat.evaluateTier(BOT_A1, OWNER_A, OWNER_A, OWNER_A, false, true, true,
                PlayerCombat.Tier.OTHER_PLAYERS));
        assertNotNull(PlayerCombat.evaluateTier(BOT_A1, OWNER_A, BOT_A2, OWNER_A, false, true, true,
                PlayerCombat.Tier.OTHER_PLAYERS));
        // Other player and other owner's agent/subagent allowed
        assertNull(PlayerCombat.evaluateTier(BOT_A1, OWNER_A, OWNER_B, OWNER_B, false, true, true,
                PlayerCombat.Tier.OTHER_PLAYERS));
        assertNull(PlayerCombat.evaluateTier(BOT_A1, OWNER_A, BOT_B1, OWNER_B, false, true, true,
                PlayerCombat.Tier.OTHER_PLAYERS));
    }

    @Test
    void anyPlayerAllowsSurvivalTargetsButBlocksCreativeSpectatorAndSelf() {
        assertNull(PlayerCombat.evaluateTier(BOT_A1, OWNER_A, OWNER_A, OWNER_A, false, true, true,
                PlayerCombat.Tier.ANY_PLAYER));
        assertNull(PlayerCombat.evaluateTier(BOT_A1, OWNER_A, BOT_A2, OWNER_A, false, true, true,
                PlayerCombat.Tier.ANY_PLAYER));
        // Creative/Spectator always immune even in Tier C
        assertEquals("Cannot attack a creative or spectator player",
                PlayerCombat.evaluateTier(BOT_A1, OWNER_A, OWNER_A, OWNER_A, true, true, true,
                        PlayerCombat.Tier.ANY_PLAYER));
        // Self always blocked
        assertEquals("Cannot target yourself",
                PlayerCombat.evaluateTier(BOT_A1, OWNER_A, BOT_A1, OWNER_A, false, true, true,
                        PlayerCombat.Tier.ANY_PLAYER));
        // Server PvP off always blocked
        assertEquals("Server PvP is disabled",
                PlayerCombat.evaluateTier(BOT_A1, OWNER_A, BOT_B1, OWNER_B, false, false, true,
                        PlayerCombat.Tier.ANY_PLAYER));
        // Team rule denial respected
        assertEquals("Server team rules prevent this attack",
                PlayerCombat.evaluateTier(BOT_A1, OWNER_A, BOT_B1, OWNER_B, false, true, false,
                        PlayerCombat.Tier.ANY_PLAYER));
    }
}
