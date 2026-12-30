package com.strata.survival;

import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class LavaTerrain {
    private static final double EPSILON = 1.0E-4;
    private final NumenPlayer body;

    LavaTerrain(NumenPlayer body) {
        this.body = body;
    }

    BlockPos touchingFire() {
        for (BlockPos pos : cells(body.getBoundingBox())) {
            if (body.level().getBlockState(pos).is(BlockTags.FIRE)) {
                return pos.immutable();
            }
        }
        return null;
    }

    BlockPos surface() {
        BlockPos lava = null;
        for (BlockPos pos : cells(body.getBoundingBox())) {
            if (body.level().getFluidState(pos).is(FluidTags.LAVA)
                    && (lava == null || pos.getY() > lava.getY() || (pos.getY() == lava.getY()
                    && pos.getX() == body.getBlockX() && pos.getZ() == body.getBlockZ()))) {
                lava = pos.immutable();
            }
        }
        if (lava == null) {
            return null;
        }
        for (int i = 0; i < 8; i++) {
            BlockPos above = lava.above();
            if (!body.level().getFluidState(above).is(FluidTags.LAVA)) {
                return lava;
            }
            lava = above;
        }
        return null;
    }

    boolean aboveLava() {
        if (com.strata.tactics.Footing.lava(body,body.getBoundingBox()
                .expandTowards(body.getDeltaMovement().multiply(1,0,1)))) return true;
        if (body.onGround()) {
            return false;
        }
        // Jumping through the fluid surface clears isInLava for a few ticks.
        AABB feet = body.getBoundingBox();
        AABB below = new AABB(feet.minX, feet.minY - 0.65, feet.minZ, feet.maxX, feet.minY, feet.maxZ);
        for (BlockPos pos : cells(below)) {
            if (body.level().getFluidState(pos).is(FluidTags.LAVA)) {
                return true;
            }
        }
        return false;
    }

    boolean halfwayOut(BlockPos surface) {
        return surface != null && body.getBoundingBox().minY >= surface.getY() + 1 - EPSILON
                && BlockPos.containing(body.getX(), surface.getY(), body.getZ()).equals(surface);
    }

    boolean canSurface(BlockPos surface) {
        if (surface == null) {
            return false;
        }
        Vec3 up = new Vec3(0, Math.max(0, surface.getY() + 1.001 - body.getY()), 0);
        return clears(body.getBoundingBox(), up);
    }

    Vec3 nearShore(BlockPos surface, double range) {
        for (Vec3 shore : banks(surface, range, 1)) {
            AABB start = body.getBoundingBox();
            Vec3 up = new Vec3(0, Math.max(0, shore.y - body.getY()) + EPSILON, 0);
            Vec3 across = new Vec3(shore.x - body.getX(), 0, shore.z - body.getZ());
            if (clears(start, up) && clears(start.move(up), across)) {
                return shore;
            }
        }
        return null;
    }

    List<Vec3> banks(BlockPos surface, double range, int rise) {
        int centerY = surface == null ? body.getBlockY() : surface.getY();
        var level = body.level();
        List<Vec3> banks = new ArrayList<>();
        int xMin = Mth.floor(body.getX() - range);
        int zMin = Mth.floor(body.getZ() - range);
        for (int x = xMin; x <= Mth.floor(body.getX() + range); x++) {
            for (int z = zMin; z <= Mth.floor(body.getZ() + range); z++) {
                double dx = x + 0.5 - body.getX();
                double dz = z + 0.5 - body.getZ();
                if (dx * dx + dz * dz > range * range) {
                    continue;
                }
                for (int y = centerY + rise; y >= centerY - 1; y--) {
                    BlockPos support = new BlockPos(x, y, z);
                    if (!level.hasChunkAt(support) || hazardous(support)
                            || !level.getBlockState(support).isFaceSturdy(level, support, Direction.UP)) {
                        continue;
                    }
                    Vec3 feet = Vec3.atBottomCenterOf(support.above());
                    if (safeLanding(feet, 0.06, 0.03)) {
                        banks.add(feet);
                        break;
                    }
                }
            }
        }
        banks.sort(Comparator.comparingDouble(body.position()::distanceToSqr));
        return banks;
    }

    boolean safeLanding(Vec3 feet, double maxDrop, double margin) {
        AABB at = body.getBoundingBox().move(feet.subtract(body.position())).inflate(margin, 0, margin);
        Vec3 down = new Vec3(0, -maxDrop, 0);
        if (!body.level().noCollision(body, at)) {
            return false;
        }
        for (BlockPos pos : cells(at.expandTowards(down))) {
            if (!body.level().hasChunkAt(pos) || hazardous(pos) || !body.level().getWorldBorder().isWithinBounds(pos)) {
                return false;
            }
        }
        Vec3 moved = Entity.collideBoundingBox(body, down, at, body.level(), List.of());
        return moved.y > down.y + EPSILON;
    }

    private boolean clears(AABB start, Vec3 delta) {
        for (BlockPos pos : cells(start.expandTowards(delta))) {
            if (!body.level().hasChunkAt(pos) || body.level().getBlockState(pos).is(BlockTags.FIRE)) {
                return false;
            }
        }
        Vec3 clipped = Entity.collideBoundingBox(body, delta, start, body.level(), List.of());
        return clipped.distanceToSqr(delta) < EPSILON * EPSILON;
    }

    private boolean hazardous(BlockPos pos) {
        var state = body.level().getBlockState(pos);
        return state.getFluidState().is(FluidTags.LAVA) || state.is(BlockTags.FIRE)
                || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CACTUS) || state.is(Blocks.POWDER_SNOW)
                || state.is(Blocks.POINTED_DRIPSTONE) || CampfireBlock.isLitCampfire(state);
    }

    static Iterable<BlockPos> cells(AABB box) {
        AABB inside = box.deflate(EPSILON);
        return BlockPos.betweenClosed(BlockPos.containing(inside.minX, inside.minY, inside.minZ),
                BlockPos.containing(inside.maxX, inside.maxY, inside.maxZ));
    }
}
