package com.strata.navigation;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PathLandingTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void cornerSupportAddsABlockToTheFall() {
        BlockPos from = new BlockPos(0, 83, 0);
        BlockPos to = new BlockPos(1, 80, 1);
        BlockPos corner = new BlockPos(0, 83, 1);
        Terrain plain = new Terrain(Map.of(from.below(), Blocks.STONE.defaultBlockState(), to.below(), Blocks.STONE.defaultBlockState()));
        Terrain raised = new Terrain(Map.of(from.below(), Blocks.STONE.defaultBlockState(), to.below(), Blocks.STONE.defaultBlockState(),
                corner, Blocks.STONE.defaultBlockState()));

        assertEquals(3, PathLanding.drop(plain, 0.6, 1.25, from, 83, to, 80, false));
        assertEquals(4, PathLanding.drop(raised, 0.6, 1.25, from, 83, to, 80, false));
        assertEquals(4, PathLanding.drop(raised, 0.6, 1.25, from, 83, new BlockPos(1, 80, 0), 80, true));
    }

    @Test
    void offsetFromA42BlockDescentTouchesTheRimBeforeTheWater() {
        BlockPos from = new BlockPos(0, 124, 0);
        BlockPos water = new BlockPos(1, 81, 0);
        Terrain open = new Terrain(Map.of(from.below(), Blocks.STONE.defaultBlockState(), water, Blocks.WATER.defaultBlockState()));
        Terrain rim = new Terrain(Map.of(from.below(), Blocks.STONE.defaultBlockState(), water, Blocks.WATER.defaultBlockState(),
                water.east(), Blocks.STONE.defaultBlockState()));
        double surface = water.getY() + open.getFluidState(water).getHeight(open, water);

        assertTrue(PathLanding.waterReached(open, 0.6, from, 124, water, surface, true));
        assertFalse(PathLanding.waterReached(rim, 0.6, from, 124, water, surface, true));
    }

    @Test
    void checksTheSupportAfterTheEditIncludingFloatingSideNeighbors() {
        BlockPos edited = new BlockPos(0, 80, 0);
        BlockState gravel = Blocks.GRAVEL.defaultBlockState();
        BlockState stone = Blocks.STONE.defaultBlockState();
        assertTrue(UnstableEdits.releasesGravityBlock(new Terrain(Map.of(edited.north(), gravel)), edited, stone));
        assertTrue(UnstableEdits.releasesGravityBlock(new Terrain(Map.of(edited, stone, edited.above(), gravel)),
                edited, Blocks.AIR.defaultBlockState()));
        assertFalse(UnstableEdits.releasesGravityBlock(new Terrain(Map.of(edited.above(), gravel)), edited, stone));
        assertFalse(UnstableEdits.releasesGravityBlock(new Terrain(Map.of(edited.north(), gravel,
                edited.north().below(), stone)), edited, stone));
    }

    @Test
    void recognizesTheHangingSupportAndPricesAOneBlockLandingOnAnUpwardTip() {
        BlockPos support = new BlockPos(0, 80, 0);
        BlockState dripstone = Blocks.POINTED_DRIPSTONE.defaultBlockState();
        BlockState hanging = dripstone.setValue(PointedDripstoneBlock.TIP_DIRECTION, Direction.DOWN);
        BlockState upward = dripstone.setValue(PointedDripstoneBlock.TIP_DIRECTION, Direction.UP);
        assertTrue(UnstableEdits.bearsStalactite(new Terrain(Map.of(support.below(), hanging)), support));
        assertFalse(UnstableEdits.bearsStalactite(new Terrain(Map.of(support.below(), upward)), support));
        assertTrue(UnstableEdits.isStalagmiteTip(upward));
        assertFalse(UnstableEdits.isStalagmiteTip(hanging));
        assertEquals(0, UnstableEdits.stalagmiteDamage(0.5, 3, 1));
        assertEquals(1, UnstableEdits.stalagmiteDamage(1, 3, 1));
    }

    private record Terrain(Map<BlockPos, BlockState> blocks) implements BlockGetter {
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState()); }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public int getHeight() { return 384; }
        @Override public int getMinY() { return -64; }
    }
}
