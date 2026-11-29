package com.strata.probe;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskResult;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.script.ErrorKind;
import com.strata.body.BodyPort;
import com.strata.body.BodyPorts;
import com.strata.body.MoveIntent;
import com.strata.task.StrataTask;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * The Phase 1 executor, now fed through the Phase 2 body port: walk in a straight line to
 * the target cell.
 *
 * <p>Every turn it reads the body, asks the port for one movement intent and one look
 * direction, and returns {@link TaskState#RUNNING} until it arrives or stops making
 * progress. It never touches Numen's body classes directly; stopping it releases the port
 * through {@link StrataTask#stop}.
 */
public final class ProbeTask extends StrataTask {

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
        this(BodyPorts.of(her), record);
    }

    public ProbeTask(BodyPort port, ProbeTaskRecord record) {
        super(port);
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
            port.stopAll();
            outcome = "walked from " + describe(start) + " to " + describe(her.blockPosition())
                    + " in " + ticks + " ticks";
            return TaskState.SUCCESS;
        }
        if (away < best - 0.01) {
            best = away;
            sinceBetter = 0;
        } else if (++sinceBetter > PATIENCE) {
            port.stopAll();
            outcome = "stopped getting closer to " + record.target().toShortString() + ", "
                    + String.format("%.1f", away) + " blocks short, standing at "
                    + her.blockPosition().toShortString();
            return TaskState.FAILED;
        }

        port.lookAt(new Vec3(goal.x, her.getEyeY(), goal.z));
        port.move(new MoveIntent(true, false, false, false, her.horizontalCollision, false, false));
        return TaskState.RUNNING;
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
