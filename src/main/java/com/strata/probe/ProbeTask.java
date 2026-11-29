package com.strata.probe;

import com.dwinovo.numen.api.entity.Controls;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskResult;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.script.ErrorKind;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * The Phase 1 executor: walk in a straight line to the target cell.
 *
 * <p>Every turn it reads the body, writes only the keyboard and the look direction
 * through the Numen body port, and returns {@link TaskState#RUNNING} until it arrives
 * or stops making progress. It never sleeps, blocks or touches the world directly.
 *
 * <p>{@link com.dwinovo.numen.api.task.TaskFactory.Runner} builds one of these per
 * dispatched record, so mutable progress lives here and not in the record: a preempted
 * task keeps its progress and resumes ticking after the reflex that took the body
 * releases it (Numen does not call {@link #start} again).
 */
public final class ProbeTask implements Task {

    /** Horizontally this close to the target centre counts as arrived. */
    private static final double ARRIVED = 0.7;

    /** Give up after this many ticks without getting closer (walking only, no digging). */
    private static final int PATIENCE = 60;

    private final ProbeTaskRecord record;

    private BlockPos start;
    private double best = Double.MAX_VALUE;
    private int sinceBetter;
    private int ticks;
    private String outcome = "";

    public ProbeTask(NumenPlayer her, ProbeTaskRecord record) {
        this.record = record;
    }

    @Override
    public String name() {
        return record.getToolName();
    }

    @Override
    public void start(NumenPlayer her) {
        start = her.blockPosition().immutable();
        ticks = 0;
    }

    @Override
    public TaskState tick(NumenPlayer her) {
        ticks++;
        Vec3 goal = Vec3.atBottomCenterOf(record.target());
        double dx = goal.x - her.getX();
        double dz = goal.z - her.getZ();
        double away = Math.sqrt(dx * dx + dz * dz);

        if (away < ARRIVED) {
            outcome = "walked from " + describe(start) + " to " + describe(her.blockPosition())
                    + " in " + ticks + " ticks";
            return TaskState.SUCCESS;
        }
        if (away < best - 0.01) {
            best = away;
            sinceBetter = 0;
        } else if (++sinceBetter > PATIENCE) {
            outcome = "stopped getting closer to " + record.target().toShortString() + ", "
                    + String.format("%.1f", away) + " blocks short, standing at "
                    + her.blockPosition().toShortString();
            return TaskState.FAILED;
        }

        her.look().at(new Vec3(goal.x, her.getEyeY(), goal.z));
        Controls keys = her.controls();
        keys.press(Controls.Key.FORWARD);
        keys.set(Controls.Key.JUMP, her.horizontalCollision);
        return TaskState.RUNNING;
    }

    /**
     * Called when a reflex or another task takes the body ({@code PREEMPTED}) and when the
     * body is gone. The keys are released by the brain on every hand-over, so stopping
     * here is only about not leaving state behind if this task is stopped for good.
     */
    @Override
    public void stop(NumenPlayer her, StopReason why) {
        her.controls().stop();
    }

    /**
     * The result must always be non-null: the task slot ships it asynchronously and a
     * {@code null} here would fail the result path instead of reporting the failure.
     */
    @Override
    public TaskResult result(TaskState terminal) {
        return switch (terminal) {
            case SUCCESS -> TaskResult.ok(outcome);
            case TIMEOUT -> TaskResult.timeout("ran out of time walking to " + record.target().toShortString()
                    + " after " + ticks + " ticks");
            case CANCELLED -> TaskResult.cancelled("stopped before reaching " + record.target().toShortString());
            default -> TaskResult.fail(ErrorKind.FAILED, outcome.isEmpty()
                    ? "could not reach " + record.target().toShortString()
                    : outcome, null);
        };
    }

    private static String describe(BlockPos pos) {
        return pos == null ? "?" : pos.toShortString();
    }
}
