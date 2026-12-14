package com.strata.navigation;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class WetPassageTest {
    @BeforeAll
    static void bootstrap() {
        NavigationWorld.bootstrap();
    }

    @Test
    void plansRealInletsOnlyAndNeverApprovesLavaOrWaterloggedSolids() {
        BlockPos p = BlockPos.ZERO;
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        blocks.put(p.above(), Blocks.WATER.defaultBlockState());
        blocks.put(p.south(), Blocks.WATER.defaultBlockState());
        blocks.put(p.below(), Blocks.LAVA.defaultBlockState());
        var state = (java.util.function.Function<BlockPos, BlockState>)
                pos -> blocks.getOrDefault(pos, Blocks.STONE.defaultBlockState());
        assertEquals(List.of(p.above(), p.south()), WetPassage.inlets(p, state));
        blocks.put(p.north(), Blocks.LAVA.defaultBlockState());
        assertTrue(WetPassage.inlets(p, state).isEmpty());
        blocks.remove(p.north());
        blocks.put(p, Blocks.KELP.defaultBlockState());
        assertTrue(WetPassage.inlets(p, state).isEmpty());
    }
}
