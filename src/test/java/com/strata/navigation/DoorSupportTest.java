package com.strata.navigation;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DoorSupportTest {
    @BeforeAll
    static void bootstrapMinecraft() {
        NavigationWorld.bootstrap();
    }

    @Test
    void recoveryPositionFitsAnUprightPlayerWithSpaceOnBothSidesOfTheDoor() {
        var lower = new BlockPos(120, -17, -350);
        for (var state : Blocks.OAK_DOOR.getStateDefinition().getPossibleStates()) {
            var panel = state.getCollisionShape(EmptyBlockGetter.INSTANCE, lower).bounds();
            var feet = DoorSupport.inside(lower, panel);
            var player = AABB.ofSize(feet.add(0, 0.9, 0), 0.6, 1.8, 0.6).inflate(0.05);
            assertFalse(player.intersects(panel.move(lower)));
            assertTrue(BlockPos.containing(feet).equals(lower));
        }
    }
}
