package com.strata.probe;

import com.dwinovo.numen.api.task.TaskRecord;

import net.minecraft.core.BlockPos;

/** Dispatch record for the dig stop-probe: dig one block until it breaks. */
public final class DigProbeTaskRecord extends TaskRecord<Void> {

    public static final String TOOL_NAME = "strata.probe.dig";
    public static final int DEADLINE_TICKS = 20 * 10;

    private final BlockPos target;

    public DigProbeTaskRecord(long deadlineGameTime, BlockPos target) {
        super(TOOL_NAME, "strata", deadlineGameTime);
        this.target = target.immutable();
    }

    public BlockPos target() {
        return target;
    }

    @Override
    public String describe() {
        return getToolName() + " " + target.toShortString();
    }
}
