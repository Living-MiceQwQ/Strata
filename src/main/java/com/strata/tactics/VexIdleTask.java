package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskState;
import com.strata.StrataMod;
import com.strata.body.BodyAction;

/** Supplies Vex's idle, upkeep and native-order behavior when Numen has no work. */
public final class VexIdleTask implements Task {

    private final VexDriver driver;
    private long resumeAt = Long.MIN_VALUE;

    private VexIdleTask(NumenPlayer body) {
        driver = new VexDriver(body, true);
    }

    public static VexIdleTask forBody(NumenPlayer body) {
        return body.state(VexIdleTask.class, () -> new VexIdleTask(body));
    }

    @Override
    public boolean canRun(NumenPlayer body) {
        if (com.strata.agent.ProgramControl.of(body).blocked()) return false;
        return body.isAlive() && body.level().getGameTime() >= resumeAt;
    }

    @Override
    public TaskState tick(NumenPlayer body) {
        BodyAction result = driver.tickOrders(() -> {});
        if (result.refused()) {
            resumeAt = body.level().getGameTime() + 40;
            StrataMod.LOG.debug("[strata-vex] idle blocked for {}: {}", body.getScoreboardName(), result.detail());
            driver.stop();
        }
        return TaskState.RUNNING;
    }

    @Override
    public void stop(NumenPlayer body, StopReason why) {
        driver.stop();
    }

    @Override
    public String name() {
        return "strata.vex.idle";
    }
}
