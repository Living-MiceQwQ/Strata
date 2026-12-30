package com.strata.api;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.entity.SummonSetup;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** Override only the initial position in this summonFor call. Keep Numen's owner checks and setup. */
public record Birth(SummonSetup setup, ServerLevel level, Vec3 feet) {
    private static final ThreadLocal<Birth> active = new ThreadLocal<>();

    static void place(SummonSetup setup, NumenPlayer caller, BlockPos pos, Runnable summon) {
        Birth previous = active.get();
        active.set(new Birth(setup, (ServerLevel) caller.level(), Vec3.atBottomCenterOf(pos)));
        try { summon.run(); }
        finally {
            if (previous == null) active.remove();
            else active.set(previous);
        }
    }

    public static Birth forSetup(SummonSetup setup) {
        Birth birth = active.get();
        return birth != null && birth.setup == setup ? birth : null;
    }
}
