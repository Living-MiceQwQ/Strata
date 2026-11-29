package com.strata.task;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskState;
import com.strata.body.RecordingBodyPort;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The one rule {@link StrataTask} adds: stopping always releases the port. */
class StrataTaskTest {

    private static StrataTask task(RecordingBodyPort port) {
        return new StrataTask(port) {
            @Override
            public TaskState tick(NumenPlayer companion) {
                return TaskState.RUNNING;
            }

            @Override
            public String name() {
                return "test";
            }
        };
    }

    @Test
    void preemptionReleasesThePort() {
        RecordingBodyPort port = new RecordingBodyPort();
        task(port).stop(null, StrataTask.StopReason.PREEMPTED);
        assertEquals(1, port.stops);
    }

    @Test
    void replacementReleasesThePort() {
        RecordingBodyPort port = new RecordingBodyPort();
        task(port).stop(null, StrataTask.StopReason.REPLACED);
        assertEquals(1, port.stops);
    }

    @Test
    void bodyGoneAlsoReleases() {
        RecordingBodyPort port = new RecordingBodyPort();
        task(port).stop(null, StrataTask.StopReason.BODY_GONE);
        assertEquals(1, port.stops);
    }
}
