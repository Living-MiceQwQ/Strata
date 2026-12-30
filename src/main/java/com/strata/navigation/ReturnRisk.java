package com.strata.navigation;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.CompanionTickDispatcher;
import com.dwinovo.numen.pathing.search.Route;
import com.strata.tactics.AutomaticThreats;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import java.util.*;

/** A short-lived memory of the approach that just forced the interrupted task to retreat. */
public final class ReturnRisk {
    private Object job;
    private Level level;
    private BlockPos entrance;
    private final Set<UUID> enemies = new HashSet<>();
    private long until;
    private int visits;
    private int progress;
    private int mark;
    private final Set<Long> newCells = new HashSet<>();
    private final Map<UUID,BlockPos> seen = new HashMap<>();

    public static ReturnRisk of(NumenPlayer b) {
        var state = b.state(ReturnRisk.class, ReturnRisk::new);
        var current = CompanionTickDispatcher.currentTaskFor(b.getUUID());
        if (state.job != current || state.level != b.level() || !b.isAlive()) {
            state.level = b.level();
            state.job = current;
            state.reset();
        }
        return state;
    }

    private void reset() {
        lastContact = null;
        enemies.clear();
        seen.clear();
        newCells.clear();
        entrance = null;
        visits = progress = mark = 0;
    }

    private long contactAt = Long.MIN_VALUE;
    private UUID lastContact;

    public void contact(NumenPlayer b, net.minecraft.world.entity.Entity source) {
        lastContact = source.getUUID();
        contactAt = b.level().getGameTime();
    }

    public boolean recent(NumenPlayer b, UUID enemy) {
        return enemy.equals(lastContact) && contactAt + 40 >= b.level().getGameTime();
    }

    public void retreat(NumenPlayer b,List<Mob> threats) {
        if (job == null || threats.isEmpty()) return;
        long now = b.level().getGameTime();
        BlockPos here = b.blockPosition();
        if (entrance == null || now > until || entrance.distSqr(here)>25 || progress-mark>5) reset();
        if (entrance == null) entrance = here;
        visits++;
        mark = progress;
        until = now + 600;
        for (var mob: threats) {
            enemies.add(mob.getUUID());
            seen.put(mob.getUUID(),mob.blockPosition());
        }
        com.strata.StrataMod.LOG.info("[strata-risk] retreat entry={} visits={} hp={}",entrance,visits,b.getHealth());
    }

    private boolean live(NumenPlayer b) {
        if (entrance == null) return false;
        if (b.level().getGameTime() > until) { reset(); return false; }
        for (UUID id : enemies) {
            if (b.level().getEntity(id) instanceof Mob m && m.isAlive()
                    && AutomaticThreats.targetOf(m)==b && (m.distanceToSqr(b)<25
                    || seen.get(id).distSqr(m.blockPosition()) < 25)) return true;
        }
        reset();
        return false;
    }

    public boolean exposed(NumenPlayer b) {
        if (!live(b)) return false;
        var field = ThreatField.sample(b);
        return visits >= 2 || b.isOnFire() || field.danger(b.level(), b.getX(),b.getY(),b.getZ(),10,List.of())
                >= .6 * (b.getHealth()+b.getAbsorptionAmount());
    }

    BlockPos unsafeStep(NumenPlayer b, List<Route.Leg> route) {
        if (!live(b)) return null;
        if (newCells.add(b.blockPosition().asLong())) progress++;
        for (var leg : route.subList(0,Math.min(6,route.size()))) {
            var m = leg.maneuver();
            if (m.to().distSqr(entrance) > 6 || m.to().distSqr(entrance) >= m.from().distSqr(entrance)) continue;
            if (visits >= 2 || b.isOnFire() || b.getHealth()+b.getAbsorptionAmount()<=6) return m.to();
        }
        return null;
    }
}
