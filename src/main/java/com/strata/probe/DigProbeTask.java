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
 * The Phase 2 stop probe: hold a dig on one block until it breaks.
 *
 * <p>It exists so "stop leaves no dig behind" can be checked on a live body: cancel it
 * mid-dig, then read the port facts and require {@code digging=false}.
 */
public final class DigProbeTask extends StrataTask {

    private final DigProbeTaskRecord record;

    private int ticks;
    private String outcome = "";

    public DigProbeTask(NumenPlayer her, DigProbeTaskRecord record) {
        this(BodyPorts.of(her), record);
    }

    public DigProbeTask(BodyPort port, DigProbeTaskRecord record) {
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
        BodyAction action = port.dig(record.target());
        if (action.status() == BodyAction.Status.DONE) {
            port.stopAll();
            outcome = action.detail() + " after " + ticks + " ticks";
            return TaskState.SUCCESS;
        }
        if (action.refused()) {
            port.stopAll();
            outcome = action.status() + ": " + action.detail();
            return TaskState.FAILED;
        }
        if (action.status() == BodyAction.Status.MISSED) {
            port.stopAll();
            outcome = action.detail();
            return TaskState.FAILED;
        }
        return TaskState.RUNNING;
    }

    @Override
    public TaskResult result(TaskState terminal) {
        return switch (terminal) {
            case SUCCESS -> TaskResult.ok(outcome);
            case TIMEOUT -> TaskResult.timeout("dig did not finish in " + ticks + " ticks");
            case CANCELLED -> TaskResult.cancelled("dig stop-probe cancelled after " + ticks + " ticks");
            default -> TaskResult.fail(ErrorKind.FAILED, outcome.isEmpty()
                    ? "could not dig " + record.target().toShortString()
                    : outcome, null);
        };
    }
}
