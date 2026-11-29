package com.strata.probe;

import com.dwinovo.numen.api.task.TaskRecord;

/** Dispatch record for a one-shot item or block interaction. */
public final class UseProbeTaskRecord extends TaskRecord<Void> {

    public static final String TOOL_NAME = "strata.probe.use";
    public static final int DEADLINE_TICKS = 20 * 5;

    public UseProbeTaskRecord(long deadlineGameTime) {
        super(TOOL_NAME, "strata", deadlineGameTime);
    }

    @Override
    public String describe() {
        return getToolName();
    }
}
