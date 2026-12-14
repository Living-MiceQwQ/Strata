package com.strata.navigation;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.pathing.api.Snapshots;
import net.minecraft.world.level.Level;

/** A one-tick continuation of plannedDive during a verified underwater edit. */
public final class PlannedWater {
    private Level level;
    private long until;
    private double remaining;

    private PlannedWater() {}

    static boolean fits(double air, double remaining) {
        return air >= remaining + 30;
    }

    static boolean reserve(NumenPlayer player, double remaining) {
        var plan = player.state(PlannedWater.class, PlannedWater::new);
        plan.level = player.level();
        plan.until = plan.level.getGameTime() + 1;
        plan.remaining = remaining;
        return active(player);
    }

    public static boolean active(NumenPlayer player) {
        var plan = player.state(PlannedWater.class, PlannedWater::new);
        return plan.level == player.level() && plan.until >= player.level().getGameTime()
                && fits(Snapshots.breath(player).now().left(), plan.remaining);
    }

    static void clear(NumenPlayer player) {
        player.state(PlannedWater.class, PlannedWater::new).level = null;
    }
}
