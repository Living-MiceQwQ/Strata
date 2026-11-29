package com.strata.body;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The port's shared behaviour, tested without a Minecraft server.
 *
 * <p>These are the invariants the GameTest/server checks rely on: every entry checks the
 * server thread, movement is replaced (not accumulated), and {@link PortLogic#stopAll()}
 * releases keys before the mouse exactly once per call.
 */
class PortLogicTest {

    private static final class FakeBackend implements PortBackend {
        int threadChecks;
        boolean onThread = true;
        MoveIntent lastMovement;
        final List<String> calls = new ArrayList<>();
        boolean mouseReleased;
        boolean movementReleased;

        @Override
        public void assertOnServerThread() {
            threadChecks++;
            if (!onThread) {
                throw new IllegalStateException("wrong thread");
            }
        }

        @Override
        public void applyMovement(MoveIntent intent) {
            lastMovement = intent;
            calls.add("move");
        }

        @Override
        public void lookAt(Vec3 point) {
            calls.add("look");
        }

        @Override
        public BodyAction attack(Entity target) {
            calls.add("attack");
            return BodyAction.done("hit");
        }

        @Override
        public BodyAction dig(BlockPos pos) {
            calls.add("dig");
            return BodyAction.progress("digging");
        }

        @Override
        public BodyAction use() {
            calls.add("use");
            return BodyAction.done("used");
        }

        @Override
        public BodyAction selectHotbar(int slot) {
            calls.add("select" + slot);
            return BodyAction.done("selected");
        }

        @Override
        public void releaseMovement() {
            movementReleased = true;
            calls.add("releaseMovement");
        }

        @Override
        public void releaseMouse() {
            mouseReleased = true;
            calls.add("releaseMouse");
        }

        @Override
        public BodyFacts facts() {
            return new BodyFacts(Vec3.ZERO, 0f, 0f, true, false, 20f, 20, 0, false, false, "empty", Set.of());
        }
    }

    private final FakeBackend backend = new FakeBackend();
    private final PortLogic port = new PortLogic(backend);

    @Test
    void movementIsReplacedNotAccumulated() {
        port.move(MoveIntent.FORWARD);
        assertEquals(MoveIntent.FORWARD, backend.lastMovement);

        port.move(MoveIntent.IDLE);
        assertEquals(MoveIntent.IDLE, backend.lastMovement);

        port.move(null);
        assertEquals(MoveIntent.IDLE, backend.lastMovement, "null intent means stop");
    }

    @Test
    void stopAllReleasesMovementThenMouse() {
        port.stopAll();

        assertEquals(List.of("releaseMovement", "releaseMouse"), backend.calls);
        assertTrue(backend.movementReleased);
        assertTrue(backend.mouseReleased);
    }

    @Test
    void stopAllIsIdempotent() {
        port.stopAll();
        port.stopAll();

        assertEquals(List.of("releaseMovement", "releaseMouse", "releaseMovement", "releaseMouse"),
                backend.calls);
    }

    @Test
    void everyEntryPointChecksTheServerThread() {
        port.move(MoveIntent.IDLE);
        port.lookAt(Vec3.ZERO);
        port.attack(null);
        port.dig(BlockPos.ZERO);
        port.use();
        port.selectHotbar(0);
        port.facts();
        port.stopAll();

        assertEquals(8, backend.threadChecks, "each public call must check the thread first");
    }

    @Test
    void offThreadCallIsRejectedBeforeTouchingTheBody() {
        backend.onThread = false;

        assertThrows(IllegalStateException.class, () -> port.move(MoveIntent.FORWARD));
        assertTrue(backend.calls.isEmpty(), "the backend must not be touched off-thread");
    }
}
