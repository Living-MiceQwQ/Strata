package com.strata.probe;

import com.dwinovo.numen.api.task.TaskResult;
import com.dwinovo.numen.api.task.TaskState;
import com.strata.body.RecordingBodyPort;
import org.junit.jupiter.api.Test;

import net.minecraft.core.BlockPos;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ProbeTask keeps its port contract: stop releases, results are never null. */
class ProbeTaskTest {

    private static ProbeTaskRecord record() {
        return new ProbeTaskRecord(ProbeTaskRecord.TOOL_NAME, Long.MAX_VALUE / 4, new BlockPos(4, 64, 0));
    }

    @Test
    void stopReleasesTheBodyPort() {
        RecordingBodyPort port = new RecordingBodyPort();
        new ProbeTask(port, record()).stop(null, ProbeTask.StopReason.PREEMPTED);
        assertTrue(port.stops > 0, "probe stop must release the port");
    }

    @Test
    void timeoutResultIsReportedNotDropped() {
        ProbeTask task = new ProbeTask(new RecordingBodyPort(), record());
        TaskResult result = task.result(TaskState.TIMEOUT);
        assertNotNull(result);
        assertFalse(result.success());
        assertTrue(result.timedOut());
        assertTrue(result.message().contains("4, 64, 0"), result.message());
    }

    @Test
    void cancelledResultIsReported() {
        TaskResult result = new ProbeTask(new RecordingBodyPort(), record())
                .result(TaskState.CANCELLED);
        assertNotNull(result);
        assertFalse(result.success());
        assertTrue(result.interrupted());
    }
}
