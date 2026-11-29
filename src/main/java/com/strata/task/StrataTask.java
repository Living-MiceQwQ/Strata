package com.strata.task;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.strata.body.BodyPort;

/**
 * Base class for every Strata task.
 *
 * <p>The only thing it adds to {@link Task} is one rule: stopping a Strata task always
 * releases the whole body port. Numen calls {@code stop(PREEMPTED)} when a reflex takes
 * the body and {@code stop(REPLACED)} when another task takes the slot; both must leave
 * no key, dig or item-use behind.
 *
 * <p>Subclasses still implement {@code tick}, {@code name} and {@code result(TaskState)};
 * the result must never be null.
 */
public abstract class StrataTask implements Task {

    protected final BodyPort port;

    protected StrataTask(BodyPort port) {
        this.port = port;
    }

    @Override
    public void stop(NumenPlayer companion, StopReason why) {
        port.stopAll();
    }
}
