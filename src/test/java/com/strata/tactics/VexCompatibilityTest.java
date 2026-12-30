package com.strata.tactics;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import vexbot.bot.ai.SwordPvpController;
import vexbot.fakeplayer.bot.BotPlayerActionPack.Action;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Check the actual mapped dependency. Unit tests run without Fabric's Mixin transformer. */
class VexCompatibilityTest {
    @Test
    void nativePursuitStillConsultsTheMiningSwitch() throws IOException {
        var specials = calls("tickSpecials");
        assertTrue(specials.contains("vexbot/EffectiveSettings.mineToTarget"));
        assertTrue(specials.contains("vexbot/bot/ai/TunnelController.tick"));
    }

    @Test
    void oneShotGuardDoesNotConsumeHeldOrRepeatedJumps() throws ReflectiveOperationException {
        var repeats = Action.class.getDeclaredField("repeats");
        repeats.setAccessible(true);
        assertEquals(1, repeats.getInt(Action.once()));
        assertNotEquals(1, repeats.getInt(Action.continuous()));
        assertNotEquals(1, repeats.getInt(Action.continuous(1)));
        assertNotEquals(1, repeats.getInt(Action.interval(1)));
    }

    @Test
    void nativeSwordTradesStillUseThePlayerAttackPermissionGate() throws IOException {
        for (String method : Set.of("tradeAttack", "tradeFlick")) {
            assertTrue(calls(method).contains("net/minecraft/server/level/ServerPlayer.attack"), method);
        }
    }

    @Test
    void nativeControllerStillUsesBothDifficultyInputsAndPrivateFallbackScan() throws IOException {
        var calls = calls(null);
        assertTrue(calls.contains("vexbot/EffectiveSettings.difficulty"));
        assertTrue(calls.contains("vexbot/EffectiveSettings.difficultyParams"));
        var auto = calls("findAutoTarget");
        assertTrue(auto.contains("vexbot/bot/ai/SwordPvpController.aiming"));
        assertTrue(auto.contains("vexbot/bot/ai/SwordPvpController.scanForAuto"));
        assertTrue(auto.contains("net/minecraft/server/level/ServerLevel.getEntitiesOfClass"));
        assertTrue(calls("scanForAuto").contains("net/minecraft/server/players/PlayerList.getPlayers"));
    }

    private static Set<String> calls(String method) throws IOException {
        var node = new ClassNode();
        try (var stream = SwordPvpController.class.getResourceAsStream("SwordPvpController.class")) {
            assertNotNull(stream);
            new ClassReader(stream).accept(node, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        }
        var calls = new HashSet<String>();
        for (var m : node.methods) {
            if (method != null && !method.equals(m.name)) continue;
            for (var instruction : m.instructions) {
                if (instruction instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name);
            }
        }
        return calls;
    }
}
