package com.strata.api;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CreativeProgressTest {
    @Test void completionRequiresVerification() {
        var writing = CreativeApi.Progress.of("op", "writing", 4267, 50, 50, 0, "");
        assertFalse(writing.terminal());
        var partial = CreativeApi.Progress.of("op", "done", 4267, 4267, 4267, 4266, "");
        assertTrue(partial.terminal());
        assertFalse(partial.ok());
        assertFalse(partial.built());
        assertTrue(CreativeApi.Progress.of("op", "done", 8, 8, 0, 8, "").built());
        assertFalse(CreativeApi.Progress.of("op", "previewed", 8, 8, 0, 8, "").built());
        assertEquals(1, partial.mismatched());
        assertTrue(CreativeApi.Progress.of("op", "done", 8, 8, 7, 8, "").ok());
        assertTrue(CreativeApi.Progress.of("op", "previewed", 8, 8, 0, 1, "").ok());
        assertFalse(CreativeApi.Progress.of("op", "cancelled", 8, 1, 1, 1, "").ok());
    }
}
