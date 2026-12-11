package com.strata.navigation;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DripstoneThickness;

/** The direct neighbor updates produced by a navigational block edit. */
public final class UnstableEdits {
    private UnstableEdits() {}

    public static boolean releasesGravityBlock(BlockGetter world, BlockPos edited, BlockState replacement) {
        if (world.getBlockState(edited).equals(replacement)) {
            return false;
        }
        if (falls(world, edited, edited, replacement)) {
            return true;
        }
        for (Direction face : Direction.values()) {
            if (falls(world, edited.relative(face), edited, replacement)) {
                return true;
            }
        }
        return false;
    }

    private static boolean falls(BlockGetter world, BlockPos block, BlockPos edited, BlockState replacement) {
        BlockState state = block.equals(edited) ? replacement : world.getBlockState(block);
        if (!(state.getBlock() instanceof FallingBlock)) {
            return false;
        }
        BlockPos support = block.below();
        BlockState supporting = support.equals(edited) ? replacement : world.getBlockState(support);
        return FallingBlock.isFree(supporting);
    }

    public static boolean bearsStalactite(BlockGetter world, BlockPos support) {
        BlockState attached = world.getBlockState(support.below());
        return attached.is(Blocks.POINTED_DRIPSTONE)
                && attached.getValue(PointedDripstoneBlock.TIP_DIRECTION) == Direction.DOWN;
    }

    public static boolean isStalagmiteTip(BlockState state) {
        return state.is(Blocks.POINTED_DRIPSTONE)
                && state.getValue(PointedDripstoneBlock.TIP_DIRECTION) == Direction.UP
                && state.getValue(PointedDripstoneBlock.THICKNESS) == DripstoneThickness.TIP;
    }

    public static int stalagmiteDamage(double height, double safeFall, double damageMultiplier) {
        return Math.max(0, Mth.floor((height + 2.5 + 1.0E-6 - safeFall) * 2.0 * damageMultiplier));
    }
}
