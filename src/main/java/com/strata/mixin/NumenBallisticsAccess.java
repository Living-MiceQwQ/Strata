package com.strata.mixin;

import com.dwinovo.numen.act.Ballistics;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import java.util.List;

/** Keep Numen's geometry and collision semantics without exposing its private simulation result. */
@Mixin(value = Ballistics.class, remap = false)
public interface NumenBallisticsAccess {
    @Invoker("projectileStart")
    static Vec3 start(Entity shooter) { throw new AssertionError(); }

    @Invoker("inheritedVelocity")
    static Vec3 inherited(Vec3 movement, boolean grounded, boolean copies) { throw new AssertionError(); }

    @Invoker("sampleBox")
    static List<Vec3> samples(AABB box) { throw new AssertionError(); }

    @Invoker("firstOtherEntityDistance")
    static double obstruction(Entity shooter, Entity target, Vec3 from, Vec3 to, double radius) {
        throw new AssertionError();
    }

    @Invoker("distanceToSegment")
    static double miss(Vec3 center, Vec3 from, Vec3 to) { throw new AssertionError(); }
}
