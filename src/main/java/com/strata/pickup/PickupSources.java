package com.strata.pickup;

import com.dwinovo.numen.api.entity.NumenPlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/** Lookup by producer for loaded drops beyond ordinary sight. No chunks are loaded to retrieve loot. */
public final class PickupSources {
    public interface Dig {
        Batch strata$batch();
    }

    /** This dig's temporary demand ends with its receipt, without editing the persistent list. */
    public static final class Batch {
        private boolean pending = true;

        public void finish() {
            pending = false;
        }

        public boolean pending() {
            return pending;
        }
    }

    private static final Map<ServerLevel, Map<UUID, Set<UUID>>> SOURCES = new WeakHashMap<>();
    private static final ThreadLocal<NumenPlayer> KILLER = new ThreadLocal<>();
    private static final ThreadLocal<NumenPlayer> TARGET_BREAK = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> TARGET_KILL = new ThreadLocal<>();
    public static boolean targetBreak(NumenPlayer b) { return TARGET_BREAK.get() == b; }
    public static boolean targetKill() { return Boolean.TRUE.equals(TARGET_KILL.get()); }

    public static boolean breaking(NumenPlayer body, net.minecraft.core.BlockPos pos, java.util.function.BooleanSupplier run) {
        var previous = TARGET_BREAK.get();
        var task = com.dwinovo.numen.api.task.CompanionTickDispatcher.currentTaskFor(body.getUUID());
        boolean target = task instanceof com.dwinovo.numen.task.dig.DigTaskRecord dig
                && dig.wantsAt(pos, body.level().getBlockState(pos));
        TARGET_BREAK.set(target ? body : null);
        try { return run.getAsBoolean(); }
        finally { if (previous == null) TARGET_BREAK.remove(); else TARGET_BREAK.set(previous); }
    }
    private static boolean registered;

    private PickupSources() {}

    public static void register() {
        if (registered) return;
        registered = true;
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof ItemEntity item) index(item, level);
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof ItemEntity item) remove(item, level);
        });
    }

    public static NumenPlayer killer() {
        return KILLER.get();
    }

    public static void loot(NumenPlayer killer, boolean requested, Runnable generate) {
        Boolean old = TARGET_KILL.get();
        TARGET_KILL.set(requested);
        NumenPlayer previous = KILLER.get();
        KILLER.set(killer);
        try {
            generate.run();
        } finally {
            if (old == null) TARGET_KILL.remove(); else TARGET_KILL.set(old);
            if (previous == null) KILLER.remove();
            else KILLER.set(previous);
        }
    }

    public static void mark(ItemEntity item, PickupOrigin source, Batch batch) {
        if (item.level() instanceof ServerLevel level) {
            remove(item, level);
            ((PickupReceipt) item).strata$mark(source, batch);
            index(item, level);
        }
    }

    private static void index(ItemEntity item, ServerLevel level) {
        PickupOrigin origin = ((PickupReceipt) item).strata$origin();
        if (origin.actor() != null && !origin.discarded()) {
            SOURCES.computeIfAbsent(level, ignored -> new HashMap<>())
                    .computeIfAbsent(origin.actor(), ignored -> new HashSet<>()).add(item.getUUID());
        }
    }

    private static void remove(ItemEntity item, ServerLevel level) {
        PickupOrigin origin = ((PickupReceipt) item).strata$origin();
        if (origin.actor() == null || origin.discarded()) return;
        var producer = SOURCES.get(level);
        if (producer == null) return;
        var ids = producer.get(origin.actor());
        if (ids != null && ids.remove(item.getUUID()) && ids.isEmpty()) producer.remove(origin.actor());
    }

    static Set<UUID> owned(NumenPlayer body) {
        return SOURCES.getOrDefault(body.level(), Map.of()).getOrDefault(body.getUUID(), Set.of());
    }
}
