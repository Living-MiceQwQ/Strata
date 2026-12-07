package com.strata.tactics;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import vexbot.bot.ai.FollowFormation;

import java.util.UUID;

/** Objective data owned by the Numen task slot. */
public sealed interface VexOrder {

    record Attack(UUID target, String name) implements VexOrder {}
    record Travel(BlockPos destination, int distance) implements VexOrder {}
    record Follow(UUID player, boolean elytra, FollowFormation.Type formation, int distance, int duration,
                  boolean owner) implements VexOrder {}
    record Retreat(UUID target, Vec3 origin, int distance) implements VexOrder {}
    record Patrol(String path, int duration) implements VexOrder {}
    record Wander(int radius, int duration) implements VexOrder {}
    record Mine(BlockPos from, BlockPos to) implements VexOrder {}
    record Upkeep(int duration) implements VexOrder {}
    record Skirmish(int duration) implements VexOrder {}
}
