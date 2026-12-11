package com.strata.navigation;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Geometry that the stock maneuver needs when pricing a fall after walking or jumping sideways. */
public final class PathLanding {
    private static final double EPSILON = 1.0E-5;
    // DropControl brakes inside this part of the destination column, without recentering.
    private static final double DROP_AHEAD = 0.4;

    private PathLanding() {}

    public static double drop(BlockGetter level, double width, double jumpHeight,
                              BlockPos from, double startY, BlockPos to, double endY, boolean walkingOff) {
        double x = from.getX() + 0.5;
        double z = from.getZ() + 0.5;
        int dx = to.getX() - from.getX();
        int dz = to.getZ() - from.getZ();
        double half = width / 2 - EPSILON;
        // Forward/back braking doesn't remove transverse drift inherited from the preceding leg.
        double halfX = half + (walkingOff && dx == 0 ? DROP_AHEAD : 0);
        double halfZ = half + (walkingOff && dz == 0 ? DROP_AHEAD : 0);
        double top = startY + jumpHeight;
        double peak = startY;
        for (BlockPos cell : BlockPos.betweenClosed(Mth.floor(Math.min(x, x + dx) - halfX), Mth.floor(startY) - 1,
                Mth.floor(Math.min(z, z + dz) - halfZ), Mth.floor(Math.max(x, x + dx) + halfX), Mth.floor(top),
                Mth.floor(Math.max(z, z + dz) + halfZ))) {
            VoxelShape shape = level.getBlockState(cell).getCollisionShape(level, cell);
            for (AABB piece : shape.toAabbs()) {
                AABB obstacle = piece.move(cell);
                if (obstacle.maxY > peak + EPSILON && obstacle.maxY <= top + EPSILON
                        && crosses(x, z, dx, dz, obstacle.inflate(halfX, 0, halfZ))) {
                    peak = obstacle.maxY;
                }
            }
        }
        return Math.max(0, peak - endY);
    }

    private static boolean crosses(double x, double z, int dx, int dz, AABB footprint) {
        if (dx == 0 && (x <= footprint.minX || x >= footprint.maxX)
                || dz == 0 && (z <= footprint.minZ || z >= footprint.maxZ)) {
            return false;
        }
        double x0 = dx == 0 ? 0 : (footprint.minX - x) / dx;
        double x1 = dx == 0 ? 1 : (footprint.maxX - x) / dx;
        double z0 = dz == 0 ? 0 : (footprint.minZ - z) / dz;
        double z1 = dz == 0 ? 1 : (footprint.maxZ - z) / dz;
        double entry = Math.max(0, Math.max(Math.min(x0, x1), Math.min(z0, z1)));
        double exit = Math.min(1, Math.min(Math.max(x0, x1), Math.max(z0, z1)));
        return entry < exit;
    }

    public static boolean waterReached(BlockGetter level, double width, BlockPos from, double startY,
                                       BlockPos to, double surface, boolean walkingOff) {
        if (startY <= surface + EPSILON) {
            return true;
        }
        double half = width / 2;
        double x = to.getX() + 0.5;
        double z = to.getZ() + 0.5;
        double dx = Integer.compare(to.getX(), from.getX());
        double dz = Integer.compare(to.getZ(), from.getZ());
        AABB shaft = new AABB(x - half, surface, z - half, x + half, startY, z + half);
        if (walkingOff) {
            double behind = Math.max(0, 0.5 - half);
            shaft = shaft.expandTowards(dx * DROP_AHEAD, 0, dz * DROP_AHEAD)
                    .expandTowards(-dx * behind, 0, -dz * behind)
                    .inflate(dz != 0 ? DROP_AHEAD : 0, 0, dx != 0 ? DROP_AHEAD : 0);
        }
        AABB swept = shaft.deflate(EPSILON);
        for (BlockPos cell : BlockPos.betweenClosed(Mth.floor(swept.minX), Mth.floor(swept.minY) - 1,
                Mth.floor(swept.minZ), Mth.floor(swept.maxX), Mth.floor(swept.maxY), Mth.floor(swept.maxZ))) {
            for (AABB piece : level.getBlockState(cell).getCollisionShape(level, cell).toAabbs()) {
                if (piece.move(cell).intersects(swept)) {
                    return false;
                }
            }
        }
        return true;
    }
}
