package com.strata.agent;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ProgramControlTest {
    @Test void staleTasksCannotCancelAnotherProgram() {
        assertFalse(ProgramControl.matches("t1","p2","t1"));
        assertFalse(ProgramControl.matches("p1","p2","t1"));
        assertFalse(ProgramControl.matches("",null,null));
        assertTrue(ProgramControl.matches("p2","p2","t1"));
        assertTrue(ProgramControl.matches("t1",null,"t1"));
    }

    @Test void readOnlyAllowlistBlocksMutatingCalls() {
        assertTrue(ReadOnlyLua.isAllowed("numen.status.self"));
        assertTrue(ReadOnlyLua.isAllowed("numen.scan.entities"));
        assertTrue(ReadOnlyLua.isAllowed("numen.inv.count"));
        assertTrue(ReadOnlyLua.isAllowed("strata.observe.region"));
        assertTrue(ReadOnlyLua.isReadOnlyCallId("ro-1234#1"));
        assertFalse(ReadOnlyLua.isReadOnlyCallId("p-1234#1"));
        assertFalse(ReadOnlyLua.isAllowed("strata.move.travel"));
        assertFalse(ReadOnlyLua.isAllowed("numen.build.place"));
        assertFalse(ReadOnlyLua.isAllowed("strata.vex.attack"));
        assertFalse(ReadOnlyLua.isAllowed("numen.mc.run"));
        assertFalse(ReadOnlyLua.isAllowed("numen.inv.make"));
    }

    @Test void truncationPreservesHeaderAndTailOutput() {
        String text = "HEADER_STDERR " + "x".repeat(3000) + " TAIL_STDOUT";
        String out = ProgramControl.truncatePreservingOutput(text, 400);
        assertTrue(out.startsWith("HEADER_STDERR"));
        assertTrue(out.endsWith("TAIL_STDOUT"));
        assertTrue(out.contains("truncated"));
        assertTrue(out.length() <= 400);
    }
}
