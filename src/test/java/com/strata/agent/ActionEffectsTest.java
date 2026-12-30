package com.strata.agent;

import com.google.gson.JsonObject;
import com.dwinovo.numen.act.Drops;
import com.dwinovo.numen.task.dig.DigCompanionTask.Dug;
import java.util.List;
import java.util.Optional;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ActionEffectsTest {
    @Test void reachedLimitCompletesEvenWhenMoreCellsRemain() {
        var result = new Dug(8,42,0,Optional.empty(),List.of());
        var effect = ActionEffects.describe(result,8);
        assertEquals("achieved",effect.get("effect").getAsString());
        assertEquals(8,effect.get("requested").getAsInt());
        assertEquals(42,effect.get("remaining_candidates").getAsInt());
        assertEquals("partial", ActionEffects.describe(result,10).get("effect").getAsString());
        assertEquals("partial", ActionEffects.describe(result,0).get("effect").getAsString());
    }
    @Test void synchronousAndBackgroundNamesUseTheSameThreshold() {
        assertEquals("done",ActionEffects.status(ActionEffects.describe(new Dug(20,1031,0,Optional.empty(),List.of()),20)));
        assertEquals("partial",ActionEffects.status(ActionEffects.describe(new Dug(1,2,0,Optional.empty(),List.of()),3)));
        assertEquals("failed",ActionEffects.status(ActionEffects.describe(new Dug(0,1,0,Optional.empty(),List.of()),1)));
    }

    @Test void onlyConfirmedOwnPickupsAreCounted() {
        var own = new Drops.Drop("minecraft:raw_iron",2,Drops.Fate.PICKED_UP,null,Optional.of("you"),Optional.empty(),Optional.empty());
        var other = new Drops.Drop("minecraft:raw_iron",3,Drops.Fate.PICKED_UP,null,Optional.of("player"),Optional.empty(),Optional.empty());
        var loose = new Drops.Drop("minecraft:stone",1,Drops.Fate.LANDED,null,Optional.empty(),Optional.empty(),Optional.empty());
        var effect = ActionEffects.describe(new Dug(4,1,1,Optional.empty(), List.of(own,other,loose,own)));
        assertEquals("partial",effect.get("effect").getAsString());
        var picked = effect.getAsJsonObject("picked_items");
        assertEquals(1,picked.size());
        assertEquals(4,picked.get("minecraft:raw_iron").getAsInt());
    }

    @Test void receiptDoesNotChangeScriptStatusOrLeakAcrossPrograms() {
        var effect = new JsonObject();
        effect.addProperty("effect","none");
        ActionEffects.record("one#1","t1",effect);
        String original = "{\"success\":true,\"message\":\"ok\"}";
        assertEquals(original,ActionEffects.attach("other",original));
        var result = JsonParser.parseString(ActionEffects.attach("one",original)).getAsJsonObject();
        assertTrue(result.get("success").getAsBoolean());
        assertEquals(effect,result.getAsJsonObject("recent_effects").get("t1"));
        assertEquals(original,ActionEffects.attach("one",original));
    }

    @Test void successfulProgramCannotTurnABlockedCellIntoACompletedBuild() {
        var miss = new com.dwinovo.numen.task.build.BuildOutstanding.Unplaced("blocked_by_entity",
                "1 cell(s) have someone in them — you are standing in it", Optional.empty(),1,List.of());
        var placed = new com.dwinovo.numen.task.build.BuildCompanionTask.Placed(1,1,0,0,0,List.of(miss),
                0,0,List.of(),List.of(),Optional.empty(),Optional.empty(),Optional.empty(),Optional.empty());
        var result = com.dwinovo.numen.api.task.TaskResult.ok("finished",placed);
        var observed = ActionEffects.describe(placed);
        assertEquals("occupied_by_self",observed.get("reason").getAsString());
        assertTrue(observed.has("retry_when"));
        assertEquals("failed",ActionEffects.status(observed));
        assertEquals("failed",ActionEffects.status(null,result));
    }

    @Test void zeroWritesCanMatchAnAlreadySatisfiedDesign() {
        assertEquals("none",ActionEffects.completion(0,1));
        assertEquals("partial",ActionEffects.completion(1,2));
        assertEquals("achieved",ActionEffects.completion(0,0));
        assertEquals("achieved",ActionEffects.completion(1,1));
    }

    @Test void keepLatestEffectsEvenWhenTheProgramFails() {
        for (int i=0;i<11;i++) ActionEffects.record("batch#"+i,"t"+i,new JsonObject());
        var receipt = JsonParser.parseString(ActionEffects.attach("batch",
                "{\"success\":false,\"message\":\"interrupted\"}")).getAsJsonObject();
        var jobs = receipt.getAsJsonObject("recent_effects");
        assertFalse(receipt.get("success").getAsBoolean());
        assertEquals(8,jobs.size());
        assertTrue(jobs.has("t10"));
        assertFalse(jobs.has("t2"));
    }

    @Test void surfacesSpecificClickDiagnosisInsteadOfOutcomeUnknown() {
        var clicked = new com.dwinovo.numen.tools.Clicks.Clicked(
                com.dwinovo.numen.tools.Clicks.Button.RIGHT,
                Optional.of(new net.minecraft.core.BlockPos(-17, 62, 15)),
                Optional.empty(),
                Optional.of(new com.dwinovo.numen.api.sdk.BlockAt("minecraft:stone", new net.minecraft.core.BlockPos(-17, 64, 14))),
                List.of());
        var effect = ActionEffects.describe(clicked, 0, "t-diag-auto");
        assertEquals("obstructed", effect.get("reason").getAsString());
        assertTrue(effect.get("observed").getAsString().contains("minecraft:stone"));

        ActionEffects.recordClickDiagnosis("t-diag-water", "not_fluid_source",
                "Aimed fluid is flowing", "Aim at source_pos");
        var waterClicked = new com.dwinovo.numen.tools.Clicks.Clicked(
                com.dwinovo.numen.tools.Clicks.Button.RIGHT,
                Optional.of(new net.minecraft.core.BlockPos(-17, 62, 15)),
                Optional.empty(), Optional.empty(), List.of());
        var waterEffect = ActionEffects.describe(waterClicked, 0, "t-diag-water");
        assertEquals("not_fluid_source", waterEffect.get("reason").getAsString());
        assertEquals("Aimed fluid is flowing", waterEffect.get("observed").getAsString());
    }
}
