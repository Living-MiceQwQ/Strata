package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.nav.CompanionPorts;
import com.dwinovo.numen.pathing.plan.CostModel;
import com.dwinovo.numen.pathing.spec.RouteSpec;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = CompanionPorts.class, remap = false)
public interface CompanionModelAccess {
    @Invoker("model")
    static CostModel strata$model(NumenPlayer player, RouteSpec spec) {
        throw new AssertionError();
    }
}
