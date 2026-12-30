package com.strata.navigation;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.nav.Trip;
import com.dwinovo.numen.nav.Walking;
import com.dwinovo.numen.pathing.search.Goals;
import com.strata.tactics.AutomaticThreats;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.spider.Spider;
import java.util.List;

public final class EmergencyPillar {
    public static boolean unsafe(Mob m) {
        return AutomaticThreats.hasRangedAttack(m) || m instanceof Spider || m instanceof Creeper;
    }

    public static Trip start(NumenPlayer b, List<Mob> threats) {
        if (!b.onGround() || b.isInWater() || b.isInLava() || threats.stream().anyMatch(EmergencyPillar::unsafe))
            return null;
        int height = SurvivalPolicy.pillarHeight(WalkResources.carried(b).blocks(),
                threats.stream().mapToDouble(b::distanceTo).min().orElse(0), threats.size());
        var p = b.blockPosition();
        var level = b.level();
        if (height == 0 || !level.getBlockState(p.below()).isSolidRender() || ThreatField.edgeCost(level,p)>0)
            return null;
        for (int i=0; i<=height+1; i++) if (!level.isEmptyBlock(p.above(i))) return null;
        for (var side : Direction.Plane.HORIZONTAL) {
            var exit = p.relative(side);
            if (!level.getBlockState(exit.below()).isSolidRender() || !level.isEmptyBlock(exit)
                    || !level.isEmptyBlock(exit.above()) || ThreatField.edgeCost(level,exit)>0) continue;
            var top = p.above(height);
            return Trip.to(b, Goals.at(top), Walking.spec(level).edit().dig(false).place(true)
                    .alterBudget(height).build(), top);
        }
        return null;
    }
}
