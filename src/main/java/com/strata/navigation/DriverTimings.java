package com.strata.navigation;

import com.strata.StrataMod;
import java.util.Arrays;
import java.util.UUID;

/** A bounded, non-overlapping sample of all survival navigation ticks, including fast ones. */
public final class DriverTimings {
    private final long[] samples = new long[1024];
    private int count;
    public void record(UUID body, long nanos) {
        samples[count++] = nanos;
        if (count < samples.length) return;
        count = 0;
        Arrays.sort(samples);
        StrataMod.LOG.info("[strata-driver] body={} samples={} p95Us={} p99Us={} maxUs={}",
                body,samples.length,samples[972]/1000,samples[1013]/1000,samples[1023]/1000);
    }
}
