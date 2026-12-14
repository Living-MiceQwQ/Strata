package com.strata.navigation;

import com.dwinovo.numen.pathing.plan.Breath;
import com.dwinovo.numen.pathing.plan.Maneuver;
import com.dwinovo.numen.pathing.world.Semantics;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;

/** At rest cancel only the water acceleration. Keep gravity, knockback and swimming inputs. */
public final class WaterTravel {
    private WaterTravel() {}

    public static Vec3 motion(Vec3 previous, Vec3 pushed, boolean water, boolean travelling) {
        return water && !travelling ? previous : pushed;
    }

    // A step counts as submerged if *either* end is wet. A one-cell air pocket
    // between two such steps is still a real place to stop and refill.
    public static boolean airAtStart(BlockGetter world, Maneuver step, double eyeHeight) {
        var p = step.from();
        return !Semantics.breathless(world, p.getX() + 0.5, step.start().feetY() + eyeHeight, p.getZ() + 0.5)
                && !Semantics.is(world, p, Semantics.Kind.FLOWING_WATER);
    }

    public static int waitTicks(Breath breath, Breath.Air air, boolean stable) {
        if (!stable || !Double.isFinite(air.left())) return 0;
        double missing = breath.maxSupply() - air.lungs() / (1.0 + Math.max(0, breath.oxygenBonus()));
        return Math.max(0, (int) Math.ceil(missing / Breath.REFILL_PER_TICK));
    }
}
