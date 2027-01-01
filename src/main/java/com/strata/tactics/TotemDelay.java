package com.strata.tactics;

/** Per body, so a change of order or controller cannot reset a consumed totem's timer. */
public final class TotemDelay {
    private long poppedAt = -1;

    public void popped(long now) {
        poppedAt = now;
    }

    public boolean waiting(long now, double seconds) {
        return poppedAt >= 0 && now >= poppedAt && now - poppedAt < Math.round(seconds * 20);
    }
}
