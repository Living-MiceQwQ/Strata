package com.strata.pickup;

import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import java.util.*;

/** Server thread only. Approval belongs to one item, player and dimension, never a type. */
public final class PickupDecisions {
    public static final String EVENT = "strata_pickup_request";
    static NumenApi events;
    private enum State { ASKED, ALLOWED, DECLINED }
    private record Request(String key, State state, long expires, boolean needed, String estimate) {}
    // Only read immutable summaries off the server thread. Journal IDs remain unchanged.
    private static final Map<String,Long> remaining = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.regex.Pattern KEY = java.util.regex.Pattern.compile(
            "(?:request=[\"']|decide[(]')([0-9a-f-]{36})");

    public static void discard(NumenPlayer b) {
        var state = b.state(PickupDecisions.class, PickupDecisions::new);
        state.requests.values().forEach(q -> remaining.remove(q.key));
        state.requests.clear();
    }

    public static void reset() { remaining.clear(); }

    public static com.dwinovo.numen.api.agent.inbox.EventQueue.Entry fresh(
            com.dwinovo.numen.api.agent.inbox.EventQueue.Entry e) {
        if (!EVENT.equals(e.type())) return e;
        var key = KEY.matcher(e.text());
        if (!key.find()) return e;
        Long ticks = remaining.get(key.group(1));
        String text = ticks == null ? "Pickup request no longer active. No decision needed."
                : e.text() + " Remaining at delivery: " + ticks + " game ticks.";
        return new com.dwinovo.numen.api.agent.inbox.EventQueue.Entry(e.type(), text, e.ts(), e.urgent(), null, e.id());
    }

    public static void received(NumenPlayer b, UUID id) {
        var state = b.state(PickupDecisions.class, PickupDecisions::new);
        var req = state.requests.remove(id);
        if (req != null) state.close(b,req,"received");
    }

    private final LinkedHashMap<String,String> resolved = new LinkedHashMap<>();
    private void close(NumenPlayer b, Request req, String result) {
        resolved.put(req.key,result);
        if (resolved.size()>32) resolved.pollFirstEntry();
        remaining.remove(req.key);
        com.strata.StrataMod.LOG.info("[strata-pickup] body={} request={} outcome={}",b.getUUID(),req.key,result);
        if (req.state == State.ALLOWED && events != null)
            events.emit(b, EVENT, Map.of("resolved",req.key), "Pickup " + req.key + ": " + result, false);
    }
    private final Map<UUID,Request> requests = new LinkedHashMap<>();
    private Object level;

    public static PickupDecisions of(NumenPlayer b) {
        var state = b.state(PickupDecisions.class, PickupDecisions::new);
        if (state.level != b.level() || !b.isAlive()) {
            state.requests.values().forEach(q -> state.close(b,q,"cancelled"));
            state.requests.clear();
            state.level = b.level();
        }
        state.expire(b);
        return state;
    }

    private long checkedAt = Long.MIN_VALUE;

    private void expire(NumenPlayer b) {
        long now = b.level().getGameTime();
        if (now == checkedAt) return;
        checkedAt = now;
        requests.entrySet().removeIf(entry -> {
            var q = entry.getValue();
            String result = null;
            if (q.expires <= now) result = "expired";
            else if (!(b.level().getEntity(entry.getKey()) instanceof ItemEntity item) || !item.isAlive()
                    || !((PickupReceipt)item).strata$availableTo(b)) result = "unavailable";
            else if (q.needed && now % 10 == 0 && !PickupNeeds.of(b).wants(item.getItem(),
                    b.getInventory().getNonEquipmentItems())) result = "demand met";
            if (result != null) {
                close(b,q,result);
                return true;
            }
            if (q.state == State.ASKED) remaining.put(q.key,q.expires-now);
            return false;
        });
    }

    boolean skipped(UUID id) {
        var q = requests.get(id);
        return q != null && q.state != State.ALLOWED;
    }

    /** The compact model view is grouped by chunk. Decisions are still per entity. */
    public String summary(NumenPlayer body) {
        if (requests.isEmpty()) return "";
        var areas = new TreeMap<String,StringBuilder>();
        requests.forEach((id,q) -> {
            if (q.state != State.ASKED || !(body.level().getEntity(id) instanceof ItemEntity item)) return;
            var chunk = item.chunkPosition();
            var group = areas.computeIfAbsent(chunk.x+","+chunk.z, k -> new StringBuilder());
            group.append(" [").append(q.key).append(" ")
                    .append(com.dwinovo.numen.api.event.NumenEvents.escape(item.getItem().toString()))
                    .append(" ").append(q.estimate).append(" left=")
                    .append(q.expires-body.level().getGameTime()).append("t]");
        });
        var result = new StringBuilder();
        areas.forEach((area,items) -> result.append("<pickup_pending chunk=\"").append(area)
                .append("\">").append(items).append("</pickup_pending>"));
        return result.toString();
    }

    public void abandoned(NumenPlayer body, UUID id) {
        if (approved(id)) close(body,requests.remove(id),"abandoned");
    }

    public boolean approved(UUID id) {
        var q = requests.get(id);
        return q != null && q.state == State.ALLOWED;
    }

    void candidates(NumenPlayer b, java.util.function.Consumer<ItemEntity> accept) {
        expire(b);
        requests.forEach((id,q) -> {
            if (q.state == State.ALLOWED && b.level().getEntity(id) instanceof ItemEntity item) accept.accept(item);
        });
    }

    public static boolean expensive(double ticks) { return ticks > 300; }

    /** Returns true if the entity is a drop produced by the agent's own requested dig/kill. */
    public static boolean isRequestedDrop(NumenPlayer body, UUID id) {
        if (body.level().getEntity(id) instanceof ItemEntity item) {
            PickupReceipt receipt = (PickupReceipt) item;
            PickupOrigin origin = receipt.strata$origin();
            if (origin.requested() && body.getUUID().equals(origin.actor())) {
                return true;
            }
            PickupSources.Batch batch = receipt.strata$batch();
            return batch != null && batch.pending();
        }
        return false;
    }

    public String check(NumenPlayer b, UUID id, double ticks, boolean complete) {
        expire(b);
        var entity = b.level().getEntity(id);
        if (entity instanceof net.minecraft.world.entity.projectile.arrow.AbstractArrow arrow
                && arrow.isAlive()
                && arrow.pickup == net.minecraft.world.entity.projectile.arrow.AbstractArrow.Pickup.ALLOWED) {
            return null;
        }
        if (!(entity instanceof ItemEntity item) || !item.isAlive()) return "pickup_target_lost";
        if (isRequestedDrop(b, id)) return null;
        var q = requests.get(id);
        if (q != null) return switch(q.state) {
            case ASKED -> "pickup_pending " + q.key;
            case DECLINED -> "pickup_declined " + q.key;
            case ALLOWED -> null;
        };
        if (!expensive(ticks) && complete) return null;
        if (requests.size() >= 64 || events == null) return "pickup_decision_queue_unavailable";
        String key = UUID.randomUUID().toString();
        remaining.put(key,1200L);
        String timing = (complete ? "" : "at least ") + Math.ceil(ticks)/20.0 + " s"
                + (complete ? "" : " (incomplete route, total time unknown)");
        requests.put(id,new Request(key,State.ASKED,b.level().getGameTime()+1200,
                PickupNeeds.of(b).wants(item.getItem(), b.getInventory().getNonEquipmentItems()),timing));
        String text = "Pick up " + item.getItem() + " at " + item.blockPosition().toShortString()
                + "? " + timing + ". Use strata.needs.decide('" + key + "', true) or pass false to decline.";
        events.emit(b, EVENT, Map.of("request", key, "item_uuid", id.toString()), text, false);
        com.strata.StrataMod.LOG.info("[strata-pickup] {}",text);
        return "pickup_pending " + key;
    }

    public String decide(NumenPlayer b, String key, boolean allow) {
        expire(b);
        for (var entry : requests.entrySet()) {
            Request q = entry.getValue();
            if (!q.key.equals(key) || q.state != State.ASKED) continue;
            if (!(b.level().getEntity(entry.getKey()) instanceof ItemEntity item) || !item.isAlive()
                    || !((PickupReceipt)item).strata$availableTo(b)) return "Item unavailable";
            entry.setValue(new Request(key,allow ? State.ALLOWED : State.DECLINED,b.level().getGameTime()+6000,q.needed,q.estimate));
            remaining.remove(key);
            com.strata.StrataMod.LOG.info("[strata-pickup] request={} allowed={}",key,allow);
            return allow ? "Queued for pickup after route and inventory recheck" : "Skipped";
        }
        return resolved.getOrDefault(key,"Request expired or already handled");
    }
}
