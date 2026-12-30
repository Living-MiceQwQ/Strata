package com.strata.tactics;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CrystalBlastTest {
    @Test void oneProtectedBlockAmongAllowedBlocksVetoesTheEntireBlast() {
        var center = new Vec3(9.5, -59, 7.5);
        var wall = new BlockPos(9, -59, 9);
        assertFalse(CrystalBlast.permitted(center, pos -> pos.equals(wall) ? 6 : -1, pos -> !pos.equals(wall)));
        assertTrue(CrystalBlast.permitted(center, pos -> pos.equals(wall) ? 6 : -1, pos -> true));
        assertTrue(CrystalBlast.permitted(center, pos -> pos.getZ() == 8 ? 1200 : pos.equals(wall) ? 6 : -1,
                pos -> false), "An obsidian barrier stops every ray before it reaches the protected wall");
    }
}
