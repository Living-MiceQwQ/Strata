package com.strata.navigation;

import com.dwinovo.numen.pathing.plan.Edit;
import com.dwinovo.numen.pathing.plan.Permit;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ThreatFieldTest {
    @BeforeAll
    static void setup() {
        NavigationWorld.bootstrap();
    }

    private static final BlockPos WALL = new BlockPos(2, 1, 0);
    private static final class Corridor implements BlockGetter {
        boolean wall, lava;
        int gap;
        public int getMinY() {
            return -64;
        }
        public int getHeight() {
            return 384;
        }
        public FluidState getFluidState(BlockPos p) {
            return getBlockState(p).getFluidState();
        }
        public BlockEntity getBlockEntity(BlockPos p) {
            return null;
        }
        public BlockState getBlockState(BlockPos p) {
            if (p.getY()<0 && p.getX()>0 && p.getX()<=gap)
                return (lava ? Blocks.LAVA : Blocks.AIR).defaultBlockState();
            return (p.getY() < 0 || wall && WALL.equals(p) ? Blocks.STONE : Blocks.AIR).defaultBlockState();
        }
    }

    @Test
    void bridgeMeasuresBothBanksEvenMidway() {
        var field = new ThreatField(List.of(),20,14000,Map.of(),false,Set.of(),Map.of(),Set.of(),6);
        var view = new Corridor();
        var start = BlockPos.ZERO;
        view.gap = 6;
        assertTrue(field.bridge(view,start,start.east()));
        assertTrue(field.bridge(view,start.east(3),start.east(4)));
        view.gap = 7;
        assertFalse(field.bridge(view,start.east(3),start.east(4)));
        view.gap = 3;
        view.wall = true;
        assertFalse(field.bridge(view,start,start.east()));
        view.wall = false;
        view.lava = true;
        assertFalse(field.bridge(view,start,start.east()));
    }

    @Test
    void edgeCostDistinguishesLavaAndDropFromLevelFloor() {
        var view = new Corridor();
        assertEquals(0,ThreatField.edgeCost(view,BlockPos.ZERO));
        view.gap = 1;
        assertEquals(2,ThreatField.edgeCost(view,BlockPos.ZERO));
        view.lava = true;
        assertEquals(12,ThreatField.edgeCost(view,BlockPos.ZERO));
    }

    @Test
    void aWallAndScheduledEditsChangeTheRay() {
        var view = new Corridor();
        var source = new SurvivalPolicy.Source(5, 0, 0, 0, 0, 0.2, 16, 6, true, 1);
        var risk = new ThreatField(List.of(source), 10, 12500, Map.of(0L, 15), false, Set.of(), Map.of(), Set.of());
        assertEquals(6, risk.danger(view, 0, 0, 0, 5, List.of()));
        var place = new Edit.Place(WALL, Blocks.AIR.defaultBlockState(), Blocks.STONE, new Permit.Allow());
        assertTrue(risk.danger(view, 0, 0, 0, 5, List.of(place)) < 1);
        view.wall = true;
        assertTrue(risk.danger(view, 0, 0, 0, 5, List.of()) < 1);
        var dig = new Edit.Dig(WALL, Blocks.STONE.defaultBlockState(), new Permit.Allow(), false, true);
        assertEquals(6, risk.danger(view, 0, 0, 0, 5, List.of(dig)));
        assertEquals(0, risk.darkness(view, BlockPos.ZERO, 0));
        assertEquals(0.35, risk.darkness(view, BlockPos.ZERO, 500));
    }

    @Test
    void nakedWalkerCannotReenterASkeletonFiringLaneAfterGrace() {
        var view = new Corridor();
        var source = new SurvivalPolicy.Source(15, 0, 0, 0, 0, 0.2, 16, 6, false, 1, "skeleton", true);
        var field = new ThreatField(List.of(source), 20, 0, Map.of(), false, Set.of(), Map.of(), Set.of());
        assertEquals("skeleton", field.reentry(view, BlockPos.ZERO.west(), BlockPos.ZERO, 10, List.of()));
        assertNull(field.reentry(view, BlockPos.ZERO, BlockPos.ZERO.west(), 10, List.of()));
        view.wall = true;
        assertNull(field.reentry(view, BlockPos.ZERO.west(), BlockPos.ZERO, 10, List.of()));
    }

    @Test
    void partitioningDoesNotLoseCrossChunkAttackers() {
        var view = new Corridor();
        var sources = Collections.nCopies(6, new SurvivalPolicy.Source(-1, 0, 0, 0, 0, 0.2, 16, 2, true, 1));
        var risk = new ThreatField(sources, 10, 0, Map.of(), false, Set.of(), ThreatField.index(sources), Set.of());
        assertEquals(12, risk.danger(view, 1, 0, 0, 0, List.of()));
        assertEquals(0, risk.danger(view, 200, 0, 0, 0, List.of()));
    }
}
