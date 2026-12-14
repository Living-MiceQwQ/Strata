package com.strata.navigation;

import com.dwinovo.numen.api.entity.DigTime;
import com.dwinovo.numen.pathing.plan.BodySnapshot;
import com.dwinovo.numen.pathing.plan.Breath;
import com.dwinovo.numen.pathing.plan.CostModel;
import com.dwinovo.numen.pathing.plan.Mobility;
import com.dwinovo.numen.pathing.plan.Permit;
import com.dwinovo.numen.pathing.plan.Threats;
import com.dwinovo.numen.pathing.search.Goals;
import com.dwinovo.numen.pathing.search.SearchView;
import com.dwinovo.numen.pathing.spec.RouteSpec;
import com.dwinovo.numen.pathing.world.BodyStats;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.ObjIntConsumer;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

class SeaPlannerTest {
    private static final BlockPos SHAFT = BlockPos.ZERO;
    private static final Vec3 SURFACE = new Vec3(-0.5, 3, 0.5);
    private static final AABB BODY = new AABB(-.3, 0, -.3, .3, 1.8, .3);

    @BeforeAll
    static void bootstrap() {
        NavigationWorld.bootstrap();
    }

    @Test
    void verifiesThreeDigEditsAndASealBeforeGivingTheRoute() {
        var world = new Seabed(Map.of(), (x, z) -> true);
        var result = plan(world, new WalkResources(1, true));
        assertEquals(SeaPlanner.Status.READY, result.status());
        assertEquals(SHAFT, result.route().shaft());
        assertEquals(SHAFT.west().above(), result.route().door());
        assertEquals(List.of(Vec3.atBottomCenterOf(result.route().door())), result.route().approach());
        assertEquals(Blocks.COBBLESTONE, result.route().seal());
    }

    @Test
    void floodedSideOrLavaBelowPreventsTheShaftAndUnloadedIsIncomplete() {
        var wall = SHAFT.below().west();
        assertFalse(SeaPlanner.shaft(new Seabed(Map.of(wall, Blocks.WATER.defaultBlockState()), (x, z) -> true),
                SHAFT, p -> true, 0, new ArrayList<>()));
        assertFalse(SeaPlanner.shaft(new Seabed(Map.of(SHAFT.below(3), Blocks.LAVA.defaultBlockState()), (x, z) -> true),
                SHAFT, p -> true, 0, new ArrayList<>()));
        var result = plan(new Seabed(Map.of(), (x, z) -> x != 0), new WalkResources(4, true));
        assertEquals(SeaPlanner.Status.INCOMPLETE, result.status());
        assertNull(result.route());
    }

    @Test
    void returnsOnlyResourceDeficitForAProvenRoute() {
        var result = plan(new Seabed(Map.of(), (x, z) -> true), new WalkResources(0, false));
        assertEquals(SeaPlanner.Status.MISSING, result.status());
        assertEquals("1 building block, 1 door", result.missing());
        assertNull(result.route());
    }

    @Test
    void ordinaryRouteCanWinWithoutDoorOrSeal() {
        var water = Blocks.WATER.defaultBlockState();
        var world = new Seabed(Map.of(SHAFT, water, SHAFT.below(), water, SHAFT.below(2), water), (x, z) -> true);
        var result = plan(world, new WalkResources(0, false));
        assertEquals(SeaPlanner.Status.ORDINARY, result.status());
        assertNotNull(result.ordinary());
        assertEquals(0, result.ordinary().alterBudget());
        assertNull(result.route());
    }
    @Test
    void exhaustedSurveyReturnsUnreachable() {
        var world = new Seabed(Map.of(SHAFT.above(), Blocks.BEDROCK.defaultBlockState()), (x, z) -> true);
        var result = plan(world, new WalkResources(1, true));
        assertEquals(SeaPlanner.Status.UNREACHABLE, result.status());
    }

    private static SeaPlanner.Result plan(SearchView world, WalkResources pack) {
        var stats = new BodyStats(EntityType.PLAYER.getDimensions(), 0.6, 0.42, 0.08, 0.1, 0.3, 4.5, false, false);
        var air = new Breath(300, 300, 0, 0, false);
        var body = new BodySnapshot(stats, GameType.SURVIVAL, 20, 3, 1, 20, 0,
                List.of(), new DigTime.Mining(0, 1, .2, -1, -1), air, Mobility.WALKER);
        var spec = RouteSpec.defaults().edit().changes(true).consent(false).build();
        var model = CostModel.of(spec, body, (change, pos, state, view) ->
                        change instanceof com.dwinovo.numen.pathing.plan.TerrainPolicy.Change.Dig
                                && pos.getY() <= 0 && (pos.getX() != 0 || pos.getZ() != 0)
                                ? Permit.deny("preserve the seabed") : Permit.ALLOW,
                () -> Optional.of(Blocks.COBBLESTONE), Threats.NONE);
        var target = SHAFT.below(2);
        return SeaPlanner.plan(world, model, target, Goals.at(target), SURFACE, BODY, 5, 3,
                new SeaPlanner.DoorBlockChoice(Blocks.OAK_DOOR, pack.door()), pack, (pos, view) -> true, () -> false);
    }

    @FunctionalInterface
    private interface Loaded {
        boolean test(int x, int z);
    }

    private record Seabed(Map<BlockPos, BlockState> overrides, Loaded loaded, WorldBorder border) implements SearchView {
        Seabed(Map<BlockPos, BlockState> overrides, Loaded loaded) {
            this(overrides, loaded, new WorldBorder());
        }

        @Override public BlockState getBlockState(BlockPos pos) {
            // Bound the survey so an exhausted search really has checked the entire tank.
            if (Math.abs(pos.getX()) > 3 || Math.abs(pos.getZ()) > 3 || pos.getY() > 5 || pos.getY() < -3) {
                return Blocks.BEDROCK.defaultBlockState();
            }
            return overrides.getOrDefault(pos,
                    (pos.getY() <= 0 ? Blocks.STONE : pos.getY() <= 4 ? Blocks.WATER : Blocks.AIR).defaultBlockState());
        }

        @Override public int getMinY() { return -64; }
        @Override public int getHeight() { return 384; }
        @Override public boolean airSection(int x, int y, int z) { return false; }
        @Override public boolean waterEvaporates(BlockPos pos) { return false; }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public boolean isLoaded(int x, int z) { return loaded.test(x, z); }

        @Override public void forEachBlock(int from, int to, Predicate<BlockState> wanted,
                                           ObjIntConsumer<BlockState> visitor) {
            for (int y = from; y < to; y++) {
                var state = getBlockState(new BlockPos(0, y, 0));
                if (wanted.test(state)) visitor.accept(state, y);
            }
        }
    }
}
