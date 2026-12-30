package com.strata.tactics;

import net.minecraft.world.phys.Vec3;
import vexbot.bot.ai.FollowFormation;

import java.util.UUID;

/** Objective data owned by the Numen task slot. */
public sealed interface VexOrder {

    record Attack(net.minecraft.world.entity.Entity original, String name) implements VexOrder {
        public UUID target() { return original.getUUID(); }
    }
    record Follow(net.minecraft.server.level.ServerPlayer original, boolean elytra, FollowFormation.Type formation, int distance, int duration) implements VexOrder {
        public UUID player() { return original.getUUID(); }
    }
    record Retreat(UUID target, Vec3 origin, int distance) implements VexOrder {}
    record Skirmish(int duration) implements VexOrder {}
}
