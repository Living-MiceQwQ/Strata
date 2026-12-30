package com.strata.tactics;

import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Reminds the agent about remaining live End crystals on the main island:
 * (a) after destroying a crystal while the dragon is alive within 300 horizontal blocks;
 * (b) when starting an attack on the dragon while crystals remain on the main island.
 */
public final class EndCrystalNotice {
    public static final String EVENT = "strata_end_crystals";
    public static final double MAIN_ISLAND_RADIUS_SQ = 90_000.0; // 300^2
    private static NumenApi events;

    private EndCrystalNotice() {}

    public static void register(NumenApi api) {
        events = api;
        api.registerEventType(EVENT, false);
    }

    public static boolean onMainIsland(double x, double z) {
        return x * x + z * z <= MAIN_ISLAND_RADIUS_SQ;
    }

    public static boolean withinHoriz300(double x1, double z1, double x2, double z2) {
        double dx = x1 - x2;
        double dz = z1 - z2;
        return dx * dx + dz * dz <= MAIN_ISLAND_RADIUS_SQ;
    }

    public static List<BlockPos> remainingCrystals(ServerLevel level, UUID excludeId) {
        return level.getEntities(EntityType.END_CRYSTAL,
                        c -> c.isAlive()
                                && (excludeId == null || !c.getUUID().equals(excludeId))
                                && onMainIsland(c.getX(), c.getZ()))
                .stream()
                .map(c -> c.blockPosition().immutable())
                .sorted(Comparator.comparingInt((BlockPos p) -> p.getX())
                        .thenComparingInt(p -> p.getZ())
                        .thenComparingInt(p -> p.getY()))
                .toList();
    }

    public static boolean liveDragonNear(ServerLevel level, Vec3 botPos) {
        return !level.getEntities(EntityType.ENDER_DRAGON,
                d -> d.isAlive() && withinHoriz300(d.getX(), d.getZ(), botPos.x, botPos.z)).isEmpty();
    }

    public static String formatRemaining(List<BlockPos> crystals) {
        if (crystals.isEmpty()) {
            return "End crystals remaining on main island: 0.";
        }
        String coords = crystals.stream()
                .map(p -> "(" + p.getX() + "," + p.getY() + "," + p.getZ() + ")")
                .collect(Collectors.joining(", "));
        return "End crystals remaining on main island (" + crystals.size() + "): " + coords + ".";
    }

    /** Returns reminder text if a dragon is alive within 300 XZ blocks; otherwise null. */
    public static String onCrystalDestroyed(NumenPlayer body, UUID destroyedId) {
        if (body.level().dimension() != Level.END) {
            return null;
        }
        ServerLevel level = body.level();
        if (!liveDragonNear(level, body.position())) {
            return null;
        }
        return formatRemaining(remainingCrystals(level, destroyedId));
    }

    /** Emits a notice when starting a dragon attack if any main-island crystal remains. Silent if 0 remain. */
    public static String onDragonAttackStarted(NumenPlayer body) {
        if (body.level().dimension() != Level.END) {
            return null;
        }
        List<BlockPos> crystals = remainingCrystals(body.level(), null);
        if (crystals.isEmpty()) {
            return null;
        }
        String message = "Warning: Ender Dragon still has active crystals! " + formatRemaining(crystals);
        if (events != null) {
            events.emit(body, EVENT, Map.of("remaining", Integer.toString(crystals.size())), message, false);
        }
        return message;
    }
}
