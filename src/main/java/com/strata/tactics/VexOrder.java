package com.strata.tactics;

import net.minecraft.world.phys.Vec3;
import vexbot.bot.ai.FollowFormation;

import java.util.UUID;

/** Objective data owned by the Numen task slot. */
public sealed interface VexOrder {

    record Attack(UUID target, String name) implements VexOrder {}
    record Follow(UUID player, boolean elytra, FollowFormation.Type formation, int distance, int duration,
                  boolean owner) implements VexOrder {}
    record Retreat(UUID target, Vec3 origin, int distance) implements VexOrder {}
    record Skirmish(int duration) implements VexOrder {}
}
