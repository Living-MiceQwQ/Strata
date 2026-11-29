package com.strata.task;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskDispatch;
import com.dwinovo.numen.api.task.TaskRecord;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The Strata-side register of the task each companion is currently running.
 *
 * <p>Numen only exposes the assigned record back through its own slot, so Strata keeps a
 * reference when it dispatches a task. This is what {@code /numen strata stop} uses; it
 * is cleared on {@code task_finished} so a stale record can never be cancelled twice.
 */
public final class StrataTasks {

    private static final Map<UUID, TaskRecord<?>> RUNNING = new ConcurrentHashMap<>();

    private StrataTasks() {}

    public static void dispatch(NumenPlayer body, TaskRecord<?> record) {
        track(body, record);
        TaskDispatch.setTask(body, record);
    }

    /** Track a record that Numen will dispatch after the current API call returns. */
    public static void track(NumenPlayer body, TaskRecord<?> record) {
        RUNNING.put(body.getUUID(), record);
    }

    public static Optional<TaskRecord<?>> current(UUID companion) {
        return Optional.ofNullable(RUNNING.get(companion));
    }

    public static void finished(UUID companion, String taskId) {
        RUNNING.computeIfPresent(companion, (id, record) ->
                record.publicId().equals(taskId) ? null : record);
    }

    public static void clear(UUID companion) {
        RUNNING.remove(companion);
    }
}
