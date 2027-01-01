package com.strata.agent;

import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AbilitiesTest {
    private static Abilities profile(boolean creative, boolean fly, boolean master, boolean admin) {
        return new Abilities(creative, false, fly, false, master, admin, false, Set.of());
    }

    @Test void flightTracksServerAbilityNotModeOrCommandLevel() {
        for (boolean creative : new boolean[]{false,true}) {
            for (boolean gm : new boolean[]{false,true}) {
                assertFalse(profile(creative,false,gm,true).available("numen.move.fly"));
                assertTrue(profile(creative,true,gm,false).available("numen.move.fly"));
            }
        }
        assertFalse(profile(false,true,true,true).available("numen.move.glide"));
        assertFalse(new Abilities(false,false,false,true,false,false,false,Set.of()).available("numen.move.glide"));
    }

    @Test void creativeOperatorAndSurvivalChildUseDifferentSkills() {
        var operator = profile(true,true,true,true);
        var child = new Abilities(false,false,false,false,false,false,true,Set.of());
        for (String name : new String[]{"strata.move.travel","numen.work.dig","strata.work.dig","strata.plan.start",
                "strata.needs.list","strata.vex.follow","numen.inv.craft","numen.build.place"}) {
            assertFalse(operator.available(name),name);
            assertTrue(child.available(name),name);
        }
        for (String name : new String[]{"strata.creative.build","strata.observe.watch","numen.creative.give"}) {
            assertTrue(operator.available(name),name);
            assertFalse(child.available(name),name);
        }
        assertTrue(child.available("strata.subagent.report"));
        assertFalse(child.available("strata.subagent.run"));
        assertTrue(operator.available("strata.subagent.run"));
        assertFalse(operator.available("strata.subagent.report"));
    }

    @Test void creatingHelpersDoesNotGrantAdministratorRights() {
        for (boolean creative : new boolean[]{true,false}) {
            assertTrue(profile(creative,false,true,true).available("strata.subagent.spawn"));
            assertTrue(profile(creative,false,true,false).available("strata.subagent.spawn"));
            assertFalse(profile(creative,false,true,false).available("strata.subagent.bind"));
            assertFalse(profile(creative,false,true,false).admin());
        }
        var builder = profile(true,true,false,false);
        assertFalse(builder.available("strata.creative.build"));
        assertTrue(builder.available("numen.build.place"));
    }

    @Test void restrictionsTakePrecedenceOverInheritedGameMaster() {
        var limited = new Abilities(true,false,true,false,true,false,true,Set.of("commands","place","pickup"));
        for (String fn : new String[]{"numen.mc.run","strata.creative.build","numen.build.place","strata.creative.pickup"})
            assertFalse(limited.available(fn));
        assertTrue(limited.available("numen.move.fly"));
    }

    @Test void manualCombatRemainsExplicitAndRestrictionsWin() {
        var observer = profile(true,true,true,true);
        assertFalse(observer.available("strata.vex.attack"));
        assertTrue(observer.callable("strata.vex.attack"));
        var pacifist = new Abilities(true,false,true,false,true,false,true,Set.of("combat"));
        assertFalse(pacifist.callable("strata.vex.attack"));
    }

    @Test void physicalPrerequisitesAreSpecificToTheAction() {
        var grounded = new Abilities(false,false,true,true,false,false,false,
                Set.of("awake","not_mounted","no_launch","break"));
        assertFalse(grounded.available("numen.use.dismount"));
        assertFalse(grounded.available("numen.use.wake"));
        assertFalse(grounded.available("numen.use.glide"));
        assertFalse(grounded.available("numen.move.glide"));
        assertFalse(grounded.available("numen.move.walk"));
        assertTrue(grounded.available("strata.move.travel"));
        assertFalse(grounded.available("numen.work.dig"));
        assertFalse(grounded.available("strata.work.dig"));
        var riding = new Abilities(false,false,true,true,false,false,false,Set.of("busy"));
        assertTrue(riding.available("numen.use.dismount"));
        assertFalse(riding.available("numen.move.fly"));
    }
}
