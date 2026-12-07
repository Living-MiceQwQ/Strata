package com.strata.tactics;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlastEscapeTest {
    @Test
    void chooseAHeadingAcrossTwoOpposingBlasts() {
        BlastEscape.Route route = BlastEscape.choose(Vec3.ZERO,
                List.of(blast(3, 6, 30), blast(-3, 6, 30)), 0.28, null, direction -> 10);

        assertNotNull(route);
        assertTrue(Math.abs(route.direction().z) > 0.99);
    }

    @Test
    void favorClearanceFromTheSoonerBlastWhenBothCannotBeEscaped() {
        BlastEscape.Route route = BlastEscape.choose(Vec3.ZERO,
                List.of(blast(2, 12, 4), blast(-2, 8, 20)), 0.28, null, direction -> 10);

        assertNotNull(route);
        assertTrue(route.direction().x < -0.5);
    }

    @Test
    void excludeAnObstructedEscapeHeading() {
        BlastEscape.Route route = BlastEscape.choose(Vec3.ZERO, List.of(blast(2, 6, 30)), 0.28, null,
                direction -> direction.x < -0.2 ? 0 : 10);

        assertNotNull(route);
        assertTrue(route.direction().x >= -0.2);
    }

    @Test
    void shieldNeedsItsWindupPlusAnEntityTick() {
        assertFalse(BlastAvoidanceChain.canBlockInTime(5, 5));
        assertTrue(BlastAvoidanceChain.canBlockInTime(6, 5));
        assertTrue(BlastAvoidanceChain.canBlockInTime(1, 0));
    }

    private static BlastEscape.Blast blast(double x, double radius, int ticks) {
        Vec3 center = new Vec3(x, 0, 0);
        return new BlastEscape.Blast(UUID.randomUUID(), "test", center, center, center, radius, ticks);
    }
}
