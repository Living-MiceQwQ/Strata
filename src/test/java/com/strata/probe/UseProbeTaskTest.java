package com.strata.probe;

import com.dwinovo.numen.api.task.TaskResult;
import com.dwinovo.numen.api.task.TaskState;
import com.strata.body.RecordingBodyPort;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UseProbeTaskTest {

    @Test
    void successfulUseIsReported() {
        UseProbeTask task = new UseProbeTask(new RecordingBodyPort(), new UseProbeTaskRecord(Long.MAX_VALUE));
        assertTrue(task.tick(null) == TaskState.SUCCESS);
        TaskResult result = task.result(TaskState.SUCCESS);
        assertNotNull(result);
        assertTrue(result.success());
    }

    @Test
    void stopReleasesTheBodyPort() {
        RecordingBodyPort port = new RecordingBodyPort();
        new UseProbeTask(port, new UseProbeTaskRecord(Long.MAX_VALUE))
                .stop(null, UseProbeTask.StopReason.PREEMPTED);
        assertTrue(port.stops > 0);
    }
}
