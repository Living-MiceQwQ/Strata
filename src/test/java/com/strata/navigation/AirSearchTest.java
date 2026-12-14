package com.strata.navigation;

import com.dwinovo.numen.api.entity.DigTime;
import com.dwinovo.numen.pathing.plan.BodySnapshot;
import com.dwinovo.numen.pathing.plan.Breath;
import com.dwinovo.numen.pathing.plan.Mobility;
import com.dwinovo.numen.pathing.search.AStar;
import com.dwinovo.numen.pathing.search.SearchView;
import com.dwinovo.numen.pathing.world.BodyStats;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.material.FluidState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.ObjIntConsumer;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

class AirSearchTest {
    @BeforeAll
    static void bootstrapMinecraft() {
        NavigationWorld.bootstrap();
    }

    @Test
    void findTheCloserSidePocketBelowNumensNormalSixtyTickReserve() {
        var stats = new BodyStats(EntityType.PLAYER.getDimensions(), 0.6, 0.42, 0.08, 0.1, 0.3, 4.5, false, false);
        var air = new Breath(45, 300, 0, 0, false);
        var body = new BodySnapshot(stats, GameType.SURVIVAL, 20, 3, 1, 20, 0,
                List.of(), new DigTime.Mining(0, 1, .2, -1, -1), air, Mobility.WALKER);
        var search = AirSearch.route(new Corridor(), BlockPos.ZERO, body);
        var found = AStar.run(search, () -> false);
        assertTrue(found.arrived());
        assertEquals(new BlockPos(-2, 0, 0), found.route().end());
        assertFalse(AStar.run(search.breathing(air.now()), () -> false).arrived());
    }

    /** Two blocks high, dry headroom at both ends, solid stone in every other direction. */
    private static final class Corridor implements SearchView {
        private final WorldBorder border = new WorldBorder();

        public BlockState getBlockState(BlockPos at) {
            if (at.getZ() != 0 || at.getX() < -2 || at.getX() > 5 || at.getY() < 0 || at.getY() > 1) {
                return Blocks.STONE.defaultBlockState();
            }
            return (at.getY() == 1 && (at.getX() == -2 || at.getX() == 5) ? Blocks.AIR : Blocks.WATER)
                    .defaultBlockState();
        }
        public int getMinY() { return -64; }
        public int getHeight() { return 384; }
        public boolean airSection(int x, int y, int z) { return false; }
        public WorldBorder border() { return border; }
        public boolean waterEvaporates(BlockPos pos) { return false; }
        public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        public boolean isLoaded(int x, int z) { return true; }
        public void forEachBlock(int from, int to, Predicate<BlockState> wanted, ObjIntConsumer<BlockState> visitor) {
            for (var block : List.of(Blocks.STONE, Blocks.WATER, Blocks.AIR)) {
                if (wanted.test(block.defaultBlockState())) visitor.accept(block.defaultBlockState(), from);
            }
        }
    }
}
