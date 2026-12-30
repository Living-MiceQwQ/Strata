package com.strata.agent;

import com.dwinovo.numen.script.ScriptCall;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ProgramSummaryTest {
    @Test
    void caughtInnerFailureSurfacesProminentlyWhileKeepingLuaSuccessTrue() {
        String receipt = "{\"success\":true,\"message\":\"ok · 2 calls · 0 s\\nstderr:\\nline 1 fail\"}";
        var calls = List.of(
                new ScriptCall.Called("numen.scan.entities", "c1", "", null),
                new ScriptCall.Called("strata.vex.attack", "c2", "", "denied")
        );
        var out = JsonParser.parseString(ProgramSummary.add(receipt, calls)).getAsJsonObject();
        assertTrue(out.get("success").getAsBoolean());
        assertTrue(out.get("had_caught_errors").getAsBoolean());
        assertEquals(1, out.get("failed_calls").getAsInt());
        assertTrue(out.get("message").getAsString().startsWith("ok_with_errors (1 caught failure) · "));
    }

    @Test
    void caughtLuaModuleErrorAlsoSurfacesAsOkWithErrors() {
        ProgramSummary.recordLuaError("prog-lua-1", "numen.inv.make", "out_of_reach");
        String receipt = "{\"success\":true,\"message\":\"ok · 3 calls · 1 s\"}";
        var out = JsonParser.parseString(ProgramSummary.add("prog-lua-1", receipt, List.of())).getAsJsonObject();
        assertTrue(out.get("success").getAsBoolean());
        assertTrue(out.get("had_caught_errors").getAsBoolean());
        assertEquals(1, out.get("failed_calls").getAsInt());
        assertEquals(1, out.getAsJsonObject("call_errors").get("numen.inv.make/OUT_OF_REACH").getAsInt());
        assertTrue(out.get("message").getAsString().startsWith("ok_with_errors (1 caught failure) · "));
    }
}
