package com.strata.tactics;

import org.junit.jupiter.api.Test;

import static com.strata.tactics.AttackProgress.Decision.*;
import static com.strata.tactics.NativeAction.*;
import static org.junit.jupiter.api.Assertions.*;

class NativeActionTest {
    @Test void alternatingStancesCannotStarvePlanningOrExpiry() {
        var progress = new AttackProgress();
        progress.observe(30, -1, false, false);
        for (int tick = 1; tick <= 340; tick++) {
            progress.observe(30, -1, false, false);
            if (!progress.reroute()) continue;
            boolean flank = tick % 2 == 0;
            boolean busy = progress.protect(flank ? NONE : MANEUVER, flank);
            assertEquals(tick < 180 ? NATIVE : tick < 320 ? PLAN : FINISH,
                    progress.decide(busy, false, false), "tick " + tick);
        }
        assertEquals(0, progress.observe(30, 341, false, false));
        for (int i = 0; i < 160; i++) progress.observe(30, 341, false, false);
        assertTrue(progress.protect(MANEUVER, false));
    }

    @Test void realActionsCanFinishEvenAfterTheStanceAllowanceIsSpent() {
        var progress = new AttackProgress();
        progress.observe(30, -1, false, false);
        for (int i = 0; i < 320; i++) {
            progress.observe(30, -1, false, false);
            if (progress.reroute()) progress.protect(MANEUVER, false);
        }
        for (var action : new NativeAction[]{AIRBORNE, COMBO, WEB, RECOVERY, ITEM_USE, HEALING, CONSTRUCTION}) {
            assertEquals(NATIVE, progress.decide(progress.protect(action, false), false, false));
        }
        assertEquals(FINISH, progress.decide(progress.protect(NONE, false), false, false));
        assertEquals(0, progress.observe(30, 345, false, false));
        assertEquals(NATIVE, progress.decide(false, false, false));
    }

    @Test void bindPrivateSignalsAndDistinguishHandlingFromTravel() {
        // Initializing NativeSignals binds all private reads against the actual dependency.
        assertFalse(NativeSignals.recovering("IDLE", "IDLE", "IDLE"));
        assertFalse(NativeSignals.recovering("GLIDE_OUT", "APPROACH", "DRIVE"));
        assertTrue(NativeSignals.recovering("STOW_SHULKER", "IDLE", "IDLE"));
        assertTrue(NativeSignals.recovering("IDLE", "COLLECT", "IDLE"));
        assertTrue(NativeSignals.recovering("IDLE", "IDLE", "PICKUP"));
    }
}
