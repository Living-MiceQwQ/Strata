package com.strata.pickup;

import com.dwinovo.numen.pathing.plan.Stance;
import com.dwinovo.numen.pathing.search.Goal;
import com.dwinovo.numen.pathing.world.Kinematics;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Refines Numen's item goal with strict overlap and excludes stands where approach failed. */
public record PickupGoal(Goal nativeGoal, AABB item, LongSet tried, java.util.UUID id) implements Goal {
    private static final double PICKUP_HORIZONTAL = 1.0;
    private static final double PICKUP_VERTICAL = 0.5;

    public PickupGoal {
        tried = LongSet.of(tried.toLongArray());
    }

    public static boolean inRange(AABB body, AABB item) {
        return body.inflate(PICKUP_HORIZONTAL, PICKUP_VERTICAL, PICKUP_HORIZONTAL).intersects(item);
    }

    @Override
    public boolean contains(int x, int y, int z, Stance stance) {
        return !tried.contains(BlockPos.asLong(x, y, z))
                && overlapsFromCell(x, z, stance.feetY(), stance.feetY())
                && nativeGoal.contains(x, y, z, stance);
    }

    @Override
    public LongSet endCells() {
        LongSet cells = new LongOpenHashSet(nativeGoal.endCells());
        cells.removeIf((long cell) -> {
            int y = BlockPos.getY(cell);
            return tried.contains(cell) || !overlapsFromCell(BlockPos.getX(cell), BlockPos.getZ(cell), y, y + 1);
        });
        return cells;
    }

    @Override
    public Heights heights() {
        return Goal.heightsOf(endCells());
    }

    @Override
    public double estimate(int x, int y, int z, Kinematics.Pace pace) {
        return nativeGoal.estimate(x, y, z, pace);
    }

    @Override
    public Anchor anchor(Vec3 from) {
        return nativeGoal.anchor(from);
    }

    // The body can lean to the cell boundary. Pickup still requires positive overlap.
    private boolean overlapsFromCell(int x, int z, double lowestFeet, double highestFeet) {
        return x + 1 + PICKUP_HORIZONTAL > item.minX && x - PICKUP_HORIZONTAL < item.maxX
                && z + 1 + PICKUP_HORIZONTAL > item.minZ && z - PICKUP_HORIZONTAL < item.maxZ
                && highestFeet + EntityType.PLAYER.getHeight() + PICKUP_VERTICAL > item.minY
                && lowestFeet - PICKUP_VERTICAL < item.maxY;
    }
}
