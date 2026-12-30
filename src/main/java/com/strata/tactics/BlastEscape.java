package com.strata.tactics;

import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;
import java.util.function.ToDoubleFunction;

final class BlastEscape {
    private static final int DIRECTIONS = 16;
    private static final double MIN_RUNWAY = 0.7;
    private static final double HEADING_PREFERENCE = 0.03;

    private BlastEscape() {}

    record Blast(UUID id, String type, Vec3 center, Vec3 nextCenter, Vec3 detonationCenter, double radius, int ticks,
                 boolean blockable) {
        Blast(UUID id, String type, Vec3 center, Vec3 nextCenter, Vec3 detonationCenter, double radius, int ticks) {
            this(id, type, center, nextCenter, detonationCenter, radius, ticks, true);
        }

        boolean threatens(Vec3 position) {
            double radiusSquared = radius * radius;
            return center.distanceToSqr(position) <= radiusSquared
                    || detonationCenter.distanceToSqr(position) <= radiusSquared;
        }
    }

    record Route(Vec3 direction, double distance) {}

    static Route choose(Vec3 position, List<Blast> blasts, double speed, Vec3 previous,
                        ToDoubleFunction<Vec3> runway) {
        Route best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        double startAngle = previous == null ? 0 : Math.atan2(previous.z, previous.x);
        for (int i = 0; i < DIRECTIONS; i++) {
            double angle = startAngle + i * Math.TAU / DIRECTIONS;
            Vec3 direction = new Vec3(Math.cos(angle), 0, Math.sin(angle));
            double distance = runway.applyAsDouble(direction);
            if (distance < MIN_RUNWAY) {
                continue;
            }
            double score = score(position, blasts, speed, direction, distance);
            if (previous != null) {
                score += HEADING_PREFERENCE * direction.dot(previous);
            }
            if (score > bestScore) {
                bestScore = score;
                best = new Route(direction, distance);
            }
        }
        return best;
    }

    private static double score(Vec3 position, List<Blast> blasts, double speed, Vec3 direction, double runway) {
        double lowestClearance = Double.POSITIVE_INFINITY;
        double danger = 0;
        for (Blast blast : blasts) {
            double run = Math.min(runway, blast.ticks() * speed);
            Vec3 atDetonation = position.add(direction.scale(run));
            double clearance = atDetonation.distanceTo(blast.detonationCenter()) - blast.radius();
            lowestClearance = Math.min(lowestClearance, clearance);
            if (clearance <= 0) {
                danger += (0.01 - clearance) / blast.ticks();
            }
        }
        // Prefer routes clear of every blast. When none fit, prioritize reducing the nearest deadlines' exposure.
        return lowestClearance > 0 ? 1 + lowestClearance : -danger;
    }
}
