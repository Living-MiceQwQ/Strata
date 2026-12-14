package com.strata.navigation;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

public final class WetPassage {
    private WetPassage() {}

    /** Only plain, replaceable water can be isolated. The ordinary Numen checks run again after placement. */
    public static List<BlockPos> inlets(BlockPos dig, Function<BlockPos, BlockState> state) {
        if (!state.apply(dig).getFluidState().isEmpty()) return List.of();
        List<BlockPos> holes = new ArrayList<>();
        for (Direction dir : Direction.values()) {
            if (dir == Direction.DOWN) continue;
            BlockPos pos = dig.relative(dir);
            BlockState nearby = state.apply(pos);
            if (nearby.getFluidState().isEmpty()) continue;
            if (!nearby.is(Blocks.WATER)) return List.of();
            if (dir == Direction.UP || nearby.getFluidState().isSource()
                    || !(state.apply(pos.below()).getBlock() instanceof LiquidBlock)) {
                holes.add(pos.immutable());
            }
        }
        return holes;
    }
}
