package com.strata.tactics;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TotemDelayTest {
    @Test void onlyARealPopStartsTheConfiguredWindow() {
        var delay = new TotemDelay();
        assertFalse(delay.waiting(0, 2));
        delay.popped(20);
        assertFalse(delay.waiting(20, -1));
        assertFalse(delay.waiting(20, 0));
        assertTrue(delay.waiting(20, .25));
        assertTrue(delay.waiting(24, .25));
        assertFalse(delay.waiting(25, .25));
        delay.popped(26);
        assertTrue(delay.waiting(27, .25));
        assertFalse(delay.waiting(1, .25));
        assertFalse(new TotemDelay().waiting(27, .25));
    }
}
