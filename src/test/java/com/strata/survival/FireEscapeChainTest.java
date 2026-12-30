package com.strata.survival;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FireEscapeChainTest {
    @Test void collectOnFirstExtinguishedTickAfterPlacement() {
        assertFalse(FireEscapeChain.readyToReclaim(0, false));
        assertTrue(FireEscapeChain.readyToReclaim(1, false));
        assertFalse(FireEscapeChain.readyToReclaim(1, true));
        assertFalse(FireEscapeChain.readyToReclaim(10, true));
        assertTrue(FireEscapeChain.readyToReclaim(11, false));
    }
}
