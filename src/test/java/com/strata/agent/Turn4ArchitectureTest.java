package com.strata.agent;

import org.junit.jupiter.api.Test;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class Turn4ArchitectureTest {

    @Test
    void directDelegationGatedOnCreativeOrOpOrAdmin() {
        var survival = new Abilities(false, false, false, false, false, false, false, Set.of());
        var opSurvival = new Abilities(false, false, false, false, true, false, false, Set.of());
        var adminSurvival = new Abilities(false, false, false, false, false, true, false, Set.of());
        var creative = new Abilities(true, false, true, false, false, false, false, Set.of());
        var spectator = new Abilities(false, true, true, false, true, true, false, Set.of());

        assertFalse(survival.canDirectDelegate());
        assertFalse(survival.available("strata.subagent.run"));
        assertFalse(survival.available("strata.subagent.start"));
        assertFalse(survival.available("strata.subagent.parallel"));
        assertFalse(survival.available("strata.subagent.result"));
        assertTrue(survival.available("strata.subagent.spawn"));
        assertTrue(survival.available("strata.subagent.tell"));

        assertTrue(opSurvival.canDirectDelegate());
        assertTrue(opSurvival.available("strata.subagent.run"));
        assertTrue(adminSurvival.canDirectDelegate());
        assertTrue(creative.canDirectDelegate());
        assertTrue(creative.available("strata.subagent.run"));
        assertFalse(spectator.canDirectDelegate());
        assertFalse(spectator.available("strata.subagent.spawn"));
    }

    @Test
    void ruleEditsAlwaysDetectedAsOwnerOnly() {
        assertTrue(ConsentDelegation.isRuleEdit("numen.permission.allow", ""));
        assertTrue(ConsentDelegation.isRuleEdit("numen.permission.remove", ""));
        assertTrue(ConsentDelegation.isRuleEdit("other.fn", "changes the owner's rules"));
        assertFalse(ConsentDelegation.isRuleEdit("numen.use.block", "unknown container"));
    }

    @Test
    void stopAttributionRewritesNonOwnerCausesOnly() {
        String raw = "stopped because the owner pressed Stop";
        assertEquals(raw, StopAttribution.rewrite(StopAttribution.Origin.OWNER, "", raw));
        assertEquals("stopped because stopped via external control",
                StopAttribution.rewrite(StopAttribution.Origin.MCP_CONTROL, null, raw));
        assertEquals("stopped because stopped by parent agent Commander",
                StopAttribution.rewrite(StopAttribution.Origin.PARENT_AGENT, "Commander", raw));

        UUID id = UUID.randomUUID();
        StopAttribution.record(id, StopAttribution.Origin.PARENT_AGENT, "OpBot");
        assertEquals("stopped because stopped by parent agent OpBot", StopAttribution.rewrite(id, raw));
        StopAttribution.clear(id);
    }

    @Test
    void runtimeStateStripsDuplicateWornWhenEquipmentPresent() {
        String withBoth = "<runtime_state><worn>head: empty; chest: iron_chestplate</worn>"
                + "<equipment head=\"-\" chest=\"minecraft:iron_chestplate 200/240\" legs=\"-\" feet=\"-\" offhand=\"-\"/></runtime_state>";
        String cleaned = ModelContext.runtime(withBoth);
        assertFalse(cleaned.contains("<worn>"));
        assertTrue(cleaned.contains("<equipment "));

        String wornOnly = "<runtime_state><worn>head: empty</worn></runtime_state>";
        assertTrue(ModelContext.runtime(wornOnly).contains("<worn>"));
    }

    @Test
    void promptsAreConciseAndDropRetiredNames() {
        var survival = new Abilities(false, false, false, false, false, false, false, Set.of());
        String desc = StrataPrompts.scriptToolDescription();
        assertTrue(desc.length() < 600);
        assertFalse(desc.contains("numen.fight.attack"));
        assertFalse(desc.contains("numen.work.mine"));
        assertFalse(desc.contains("numen.work.collect"));

        String line = StrataPrompts.delegationLine(survival);
        assertTrue(line.contains("autonomous"));
        assertFalse(line.contains("direct"));

        String cleaned = StrataPrompts.cleanInstincts(
                "在水里不动手时浮在水面上不往下沉;整个人已经在水下时不会自己浮上来\n自动应对身边的危险。;");
        assertFalse(cleaned.contains("。;"));
        assertTrue(cleaned.contains("潜水换气"));
    }

    @Test
    void creativeApiDocsRecommendNumenShape() throws Exception {
        assertEquals(16384, com.strata.api.CreativeApi.MAX_CELLS);
        var previewFn = com.strata.api.CreativeApi.class
                .getMethod("preview", com.dwinovo.numen.api.sdk.ServerCall.class, com.strata.api.CreativeApi.Blueprint.class)
                .getAnnotation(com.dwinovo.numen.api.sdk.Fn.class);
        var buildFn = com.strata.api.CreativeApi.class
                .getMethod("build", com.dwinovo.numen.api.sdk.ServerCall.class, com.strata.api.CreativeApi.Blueprint.class)
                .getAnnotation(com.dwinovo.numen.api.sdk.Fn.class);
        var shapesFn = com.strata.api.CreativeApi.class
                .getMethod("shapes", com.dwinovo.numen.api.sdk.ServerCall.class, com.strata.api.CreativeApi.ShapeBatch.class)
                .getAnnotation(com.dwinovo.numen.api.sdk.Fn.class);
        assertNotNull(previewFn);
        assertNotNull(buildFn);
        assertNotNull(shapesFn);
        assertTrue(previewFn.value().contains("numen.shape"));
        assertTrue(buildFn.value().contains("numen.shape"));
        assertTrue(shapesFn.value().contains("16384"));
    }

    @Test
    void survivalApiIndexAndPromptAreSlimmed() {
        String raw = """
                ---A list of cells, each a Block or a Pos.
                ---@class Cells
                ---@field shift fun(self: Cells): Cells
                ---A selection that knows its shape (WorldEdit's regions)
                ---@class Region
                ---@field snowsmooth fun(self: Region): Cells
                ---What a failed call raises.
                ---@class Error
                numen.shape — huge list of 50 functions
                - numen.fight:  ()
                - numen.shape: huge WorldEdit summary
                """;
        String slim = StrataPrompts.slimSurvivalApiIndex(raw);
        assertFalse(slim.contains("numen.fight:"));
        assertFalse(slim.contains("snowsmooth"));
        assertTrue(slim.contains("---@class Region"));
        assertTrue(slim.contains("---@class Cells"));
        assertTrue(slim.contains("numen.api.help(\"numen.shape\")"));

        String core = StrataPrompts.survivalCore();
        assertFalse(core.contains("strata.plan.start()"));
        assertTrue(core.contains("ONE window"));
        assertTrue(core.contains("Hands-off"));
        assertTrue(core.contains("strata.move.travel"));
        assertFalse(core.contains("numen.move.walk") || core.contains("numen.move.glide"));
        assertTrue(core.contains("lethal fall"));
    }
}
