package com.strata.body;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * A read-only picture of the body at one instant.
 *
 * <p>Tasks read this instead of poking at the {@code NumenPlayer} directly, so a future
 * backend (a different body implementation) only has to fill this record.
 */
public record BodyFacts(
        Vec3 position,
        float yaw,
        float pitch,
        boolean onGround,
        boolean inWater,
        float health,
        int foodLevel,
        int selectedSlot,
        boolean usingItem,
        boolean digging,
        String mainHandItem,
        java.util.Set<String> heldKeys) {

    public BodyFacts {
        heldKeys = java.util.Set.copyOf(heldKeys);
    }

    public BlockPos blockPos() {
        return BlockPos.containing(position);
    }
}
