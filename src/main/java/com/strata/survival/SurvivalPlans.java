package com.strata.survival;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.StrataMod;

import net.minecraft.core.BlockPos;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Small durable state store for the survival slice.
 *
 * <p>Numen owns the executable task and its replay semantics. Strata stores only the
 * milestone and the last death location, keyed by the stable companion UUID. A respawn
 * therefore continues at a known boundary without retaining a dead body reference.
 */
public final class SurvivalPlans {

    public record Snapshot(UUID companion, SurvivalStage stage, int deaths, BlockPos lastDeath,
                           boolean recovering) {}

    private static final Map<UUID, Mutable> PLANS = new ConcurrentHashMap<>();
    private static Path store;

    private SurvivalPlans() {}

    public static synchronized void configure(Path configDir) {
        store = configDir.resolve("strata-survival.properties");
        load();
    }

    public static Snapshot start(NumenPlayer body) {
        Mutable plan = PLANS.computeIfAbsent(body.getUUID(), ignored -> new Mutable());
        plan.stage = SurvivalStage.COLLECT;
        plan.recovering = false;
        save();
        return snapshot(body.getUUID(), plan);
    }

    public static Snapshot mark(NumenPlayer body, SurvivalStage stage) {
        Mutable plan = PLANS.computeIfAbsent(body.getUUID(), ignored -> new Mutable());
        plan.stage = stage;
        plan.recovering = false;
        save();
        return snapshot(body.getUUID(), plan);
    }

    public static Snapshot onDeath(NumenPlayer body) {
        Mutable plan = PLANS.get(body.getUUID());
        if (plan == null || plan.stage == SurvivalStage.IDLE || plan.stage == SurvivalStage.COMPLETE) {
            return plan == null
                    ? new Snapshot(body.getUUID(), SurvivalStage.IDLE, 0, null, false)
                    : snapshot(body.getUUID(), plan);
        }
        plan.stage = SurvivalStage.DEATH_RECOVERY;
        plan.deaths++;
        plan.lastDeath = body.blockPosition().immutable();
        plan.recovering = true;
        save();
        return snapshot(body.getUUID(), plan);
    }

    public static Snapshot onSpawn(NumenPlayer body) {
        Mutable plan = PLANS.computeIfAbsent(body.getUUID(), ignored -> new Mutable());
        boolean recovering = plan.recovering || plan.stage == SurvivalStage.DEATH_RECOVERY;
        if (recovering) {
            plan.stage = SurvivalStage.COLLECT;
            plan.recovering = false;
            save();
            Snapshot resumed = snapshot(body.getUUID(), plan);
            return new Snapshot(resumed.companion(), resumed.stage(), resumed.deaths(), resumed.lastDeath(), true);
        }
        return snapshot(body.getUUID(), plan);
    }

    public static Snapshot current(UUID companion) {
        Mutable plan = PLANS.get(companion);
        return plan == null ? null : snapshot(companion, plan);
    }

    public static void clear(UUID companion) {
        PLANS.remove(companion);
        save();
    }

    private static Snapshot snapshot(UUID id, Mutable plan) {
        return new Snapshot(id, plan.stage, plan.deaths, plan.lastDeath, plan.recovering);
    }

    private static synchronized void load() {
        PLANS.clear();
        if (store == null || !Files.isRegularFile(store)) {
            return;
        }
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(store)) {
            properties.load(reader);
        } catch (IOException e) {
            StrataMod.LOG.warn("[strata-survival] could not load recovery state {}", store, e);
            return;
        }
        for (String key : properties.stringPropertyNames()) {
            if (!key.endsWith(".stage")) {
                continue;
            }
            String rawId = key.substring(0, key.length() - ".stage".length());
            try {
                UUID id = UUID.fromString(rawId);
                Mutable plan = new Mutable();
                plan.stage = SurvivalStage.valueOf(properties.getProperty(key, SurvivalStage.IDLE.name()));
                plan.deaths = Integer.parseInt(properties.getProperty(rawId + ".deaths", "0"));
                plan.recovering = Boolean.parseBoolean(properties.getProperty(rawId + ".recovering", "false"));
                if (properties.containsKey(rawId + ".deathPos")) {
                    String[] parts = properties.getProperty(rawId + ".deathPos").split(",");
                    if (parts.length == 3) {
                        plan.lastDeath = new BlockPos(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
                    }
                }
                PLANS.put(id, plan);
            } catch (RuntimeException invalid) {
                StrataMod.LOG.warn("[strata-survival] ignored invalid state key {}", key);
            }
        }
    }

    private static synchronized void save() {
        if (store == null) {
            return;
        }
        Properties properties = new Properties();
        PLANS.forEach((id, plan) -> {
            String prefix = id.toString();
            properties.setProperty(prefix + ".stage", plan.stage.name());
            properties.setProperty(prefix + ".deaths", Integer.toString(plan.deaths));
            properties.setProperty(prefix + ".recovering", Boolean.toString(plan.recovering));
            if (plan.lastDeath != null) {
                properties.setProperty(prefix + ".deathPos", plan.lastDeath.getX() + ","
                        + plan.lastDeath.getY() + "," + plan.lastDeath.getZ());
            }
        });
        try {
            Path parent = store.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path temporary = store.resolveSibling(store.getFileName() + ".tmp");
            try (Writer writer = Files.newBufferedWriter(temporary)) {
                properties.store(writer, "Strata survival recovery state");
            }
            try {
                Files.move(temporary, store, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, store, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            StrataMod.LOG.warn("[strata-survival] could not save recovery state {}", store, e);
        }
    }

    private static final class Mutable {
        private SurvivalStage stage = SurvivalStage.IDLE;
        private int deaths;
        private BlockPos lastDeath;
        private boolean recovering;
    }
}
