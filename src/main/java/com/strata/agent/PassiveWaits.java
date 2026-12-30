package com.strata.agent;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;
import com.dwinovo.numen.api.task.TaskRecord;
import com.dwinovo.numen.api.task.TaskResult;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.task.wait.WaitTaskRecord;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.api.sdk.Fn;
import com.dwinovo.numen.api.sdk.Job;
import com.dwinovo.numen.api.sdk.ServerCall;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Waits suspend their Lua caller without occupying either of Numen's body slots. */
public final class PassiveWaits {
    public static final String PORTAL = "strata.travel_state.changed";
    private record Wait(WaitTaskRecord record, Consumer<TaskResult> reply, Object origin) {}

    public record Origin(@Doc("Starting dimension.") String dimension) {}

    @Fn("Wait up to six seconds for a dimension change after entering a portal.")
    public static Job<Double> changed(ServerCall call, Origin origin) {
        boolean same = call.her().level().dimension().identifier().toString().equals(origin.dimension());
        return Job.of(new WaitTaskRecord(call, same ? 6 : 0.05));
    }

    private final List<Wait> pending = new ArrayList<>();

    public static PassiveWaits of(NumenPlayer body) {
        return body.state(PassiveWaits.class, PassiveWaits::new);
    }

    public void start(NumenPlayer body, WaitTaskRecord record, Consumer<TaskResult> reply) {
        record.markStarted(body.level().getGameTime());
        record.setState(TaskState.RUNNING);
        pending.add(new Wait(record, reply, PORTAL.equals(record.getToolName()) ? body.level().dimension() : null));
    }

    public TaskRecord<?> byCall(String id) {
        for (Wait wait : pending) {
            if (id.equals(wait.record().getToolCallId())) {
                return wait.record();
            }
        }
        return null;
    }

    public List<WaitTaskRecord> records() {
        return pending.stream().map(Wait::record).toList();
    }

    public void cancel(TaskRecord.StopCause cause) {
        pending.forEach(wait -> wait.record().stop(cause));
    }

    public void tick(NumenPlayer body) {
        long now = body.level().getGameTime();
        for (Wait wait : List.copyOf(pending)) {
            WaitTaskRecord record = wait.record();
            if (!record.getState().isTerminal() && now < record.until
                    && (wait.origin() == null || wait.origin() == body.level().dimension())) {
                continue;
            }
            pending.remove(wait);
            double elapsed = Math.round(Math.max(0, now - record.getStartedGameTime()) / 2.0) / 10.0;
            boolean cancelled = record.getStopCause() != null;
            TaskResult result = cancelled
                    ? TaskResult.cancelled("stopped waiting after " + elapsed + "s of " + record.seconds + "s", elapsed)
                            .stoppedBy(record.getStopCause())
                    : TaskResult.ok("waited " + elapsed + "s", elapsed);
            record.setState(cancelled ? TaskState.CANCELLED : TaskState.SUCCESS);
            record.setResult(result);
            if (wait.reply() != null) {
                wait.reply().accept(result);
            } else {
                NumenEvents.taskFinished(body, record.publicId(), record.getToolName(),
                        cancelled ? "stopped" : "done", result, record.function());
            }
        }
    }

    public void onDeath(NumenPlayer body) {
        for (Wait wait : pending) {
            WaitTaskRecord record = wait.record();
            if (record.isAsync()) {
                NumenEvents.taskFinished(body, record.publicId(), record.getToolName(), "interrupted",
                        TaskResult.cancelled("waiting interrupted by death"), record.function());
            }
        }
        pending.clear();
    }
}
