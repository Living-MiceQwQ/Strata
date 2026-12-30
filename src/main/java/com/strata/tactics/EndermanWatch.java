package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import net.minecraft.world.entity.LivingEntity;
import java.util.*;

public final class EndermanWatch {
    private final Map<UUID,Long> waiting = new HashMap<>();
    private final Set<UUID> defending = new HashSet<>();
    private Object level;
    public static EndermanWatch of(NumenPlayer b) {
        var w = b.state(EndermanWatch.class, EndermanWatch::new);
        if (w.level != b.level() || !b.isAlive()) {
            w.waiting.clear();
            w.defending.clear();
            w.level = b.level();
        }
        return w;
    }

    void defer(NumenPlayer b, LivingEntity e) {
        waiting.put(e.getUUID(), b.level().getGameTime()+200);
    }

    public String summary(NumenPlayer body) {
        for (var id : waiting.keySet()) {
            if (body.level().getEntity(id) instanceof net.minecraft.world.entity.Mob mob
                    && mob.isAlive() && AutomaticThreats.targetOf(mob) == body) {
                return "<active_threat id=\"" + NumenEvents.escape(com.dwinovo.numen.api.sdk.EntityLabel.of(mob))
                        + "\" pursuit=\"deferred\"/>";
            }
        }
        return "";
    }

    public boolean wouldProvokeAnother(NumenPlayer b, LivingEntity target) {
        if (!(target instanceof net.minecraft.world.entity.NeutralMob)
                || !(target instanceof net.minecraft.world.entity.Mob next)
                || AutomaticThreats.targetOf(next)==b) return false;
        return waiting.keySet().stream().anyMatch(id -> !id.equals(next.getUUID())
                && b.level().getEntity(id) instanceof net.minecraft.world.entity.monster.EnderMan prior
                && prior.isAlive() && AutomaticThreats.targetOf(prior)==b);
    }

    public boolean deferred(NumenPlayer b, LivingEntity target) {
        Long until = waiting.get(target.getUUID());
        return until != null && until >= b.level().getGameTime() && target instanceof net.minecraft.world.entity.monster.EnderMan mob
                && AutomaticThreats.targetOf(mob) == b && StrikePoint.melee(b, target) == null;
    }

    public void tick(NumenPlayer b) {
        if (waiting.isEmpty()) return;
        long now = b.level().getGameTime();
        waiting.entrySet().removeIf(entry -> {
            UUID id = entry.getKey();
            if (b.level().getEntity(id) instanceof LivingEntity e) {
                if (e.isDeadOrDying()) return true;
                if (now <= entry.getValue() && StrikePoint.melee(b,e) != null) defending.add(id);
                if (defending.contains(id) && (StrikePoint.melee(b,e) != null
                        || com.strata.body.BodySchedule.of(b).combat() && e.distanceToSqr(b) <= 25)) return false;
            }
            return now > entry.getValue();
        });
        defending.retainAll(waiting.keySet());
    }

    public void killed(NumenPlayer b, LivingEntity e) {
        UUID id = e.getUUID();
        if (!waiting.containsKey(id) || !com.strata.body.BodySchedule.of(b).combat()) return;
        if (b.level().getGameTime() <= waiting.get(id) || defending.contains(id))
            NumenEvents.emit(b, EventTypes.REFLEX, Map.of("reflex","previous_target","target",id.toString()),
                    "Self-defense killed the Enderman previously left alive after disengaging: " + id, false);
        waiting.remove(id);
        defending.remove(id);
    }
}
