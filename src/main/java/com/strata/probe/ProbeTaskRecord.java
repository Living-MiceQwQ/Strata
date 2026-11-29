package com.strata.probe;

import com.dwinovo.numen.api.task.TaskRecord;

import net.minecraft.core.BlockPos;

/**
 * One deterministic straight walk on the Numen body.
 *
 * <p>{@link TaskRecord} carries the task's identity and deadline; it has no serialisation
 * contract (Numen restores work by replaying the call, not by saving task state), so
 * everything needed to run lives in plain fields here.
 */
public final class ProbeTaskRecord extends TaskRecord<Void> {

    /** The tool name shown in {@code <current_task>} and in {@code task_finished}. */
    public static final String TOOL_NAME = "strata.probe.walk";

    /** A short walk never needs more than 30 seconds; the slot times the task out. */
    public static final int DEADLINE_TICKS = 30 * 20;

    private final BlockPos target;

    public ProbeTaskRecord(String toolName, long deadlineGameTime, BlockPos target) {
        super(toolName, "strata", deadlineGameTime);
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
