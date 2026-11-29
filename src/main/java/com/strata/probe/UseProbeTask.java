package com.strata.probe;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskResult;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.script.ErrorKind;
import com.strata.body.BodyAction;
import com.strata.body.BodyPort;
import com.strata.body.BodyPorts;
import com.strata.task.StrataTask;

/**
 * A scheduler-owned one-shot use probe. Keeping this action in a task means a command
 * cannot drive the body beside Numen's task arbiter.
 */
public final class UseProbeTask extends StrataTask {

    private final UseProbeTaskRecord record;
    private int ticks;
    private String outcome = "";

    public UseProbeTask(NumenPlayer her, UseProbeTaskRecord record) {
        this(BodyPorts.of(her), record);
    }

    public UseProbeTask(BodyPort port, UseProbeTaskRecord record) {
        super(port);
        this.record = record;
    }

    @Override
    public String name() {
        return record.getToolName();
    }

    @Override
    public TaskState tick(NumenPlayer her) {
        ticks++;
        BodyAction action = port.use();
        if (action.status() == BodyAction.Status.DONE) {
            port.stopAll();
            outcome = action.detail();
            return TaskState.SUCCESS;
        }
        if (action.refused() || action.status() == BodyAction.Status.MISSED) {
            port.stopAll();
            outcome = action.status() + ": " + action.detail();
            return TaskState.FAILED;
        }
        return TaskState.RUNNING;
    }

    @Override
    public TaskResult result(TaskState terminal) {
        return switch (terminal) {
            case SUCCESS -> TaskResult.ok(outcome);
            case TIMEOUT -> TaskResult.timeout("use did not complete after " + ticks + " ticks");
            case CANCELLED -> TaskResult.cancelled("use cancelled after " + ticks + " ticks");
            default -> TaskResult.fail(ErrorKind.FAILED,
                    outcome.isEmpty() ? "use action failed" : outcome, null);
        };
    }
}
