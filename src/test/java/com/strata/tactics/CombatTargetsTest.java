package com.strata.tactics;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CombatTargetsTest {
    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void useMeleeForProjectileImmunityAndWaitForAnOpenShulker() {
        assertEquals(CombatTargets.MELEE, CombatTargets.of(EntityType.ENDERMAN, false));
        assertEquals(CombatTargets.MELEE, CombatTargets.of(EntityType.BREEZE, false));
        assertEquals(CombatTargets.NORMAL, CombatTargets.of(EntityType.WITHER, false));
        assertEquals(CombatTargets.MELEE, CombatTargets.of(EntityType.WITHER, true));
        assertEquals(CombatTargets.MELEE, CombatTargets.of(EntityType.ENDER_DRAGON, true));
        assertEquals(CombatTargets.NORMAL, CombatTargets.of(EntityType.ENDER_DRAGON, false));
        assertEquals(CombatTargets.HOLD, CombatTargets.of(EntityType.SHULKER, true));
        assertEquals(CombatTargets.NORMAL, CombatTargets.of(EntityType.SHULKER, false));
        assertEquals(CombatTargets.NORMAL, CombatTargets.of(EntityType.ZOMBIE, false));
    }

    @Test
    void shellHoldYieldsToRetargetingAndOpeningBeforeTimeout() {
        assertEquals(ShellShot.Step.APPROACH, ShellShot.decide(0, true, false));
        assertEquals(ShellShot.Step.APPROACH, ShellShot.decide(119, true, false));
        assertEquals(ShellShot.Step.ALTERNATE, ShellShot.decide(120, true, false));
        assertEquals(ShellShot.Step.OPEN, ShellShot.decide(120, false, false));
        assertEquals(ShellShot.Step.SWITCH, ShellShot.decide(1, true, true));
        assertEquals(ShellShot.Step.SWITCH, ShellShot.decide(120, false, true));
    }

    @Test
    void meleeChecksAnActualDragonPartEvenWhenItsCenterIsOutOfReach() {
        AABB wing = new AABB(2, 0, 0, 6, 2, 4);
        Vec3 eye = new Vec3(0, 1, 2);
        Vec3 point = DragonContact.reachablePoint(wing, eye, 3);
        assertTrue(wing.contains(point));
        assertTrue(eye.distanceTo(point) < 3);
        assertNull(DragonContact.reachablePoint(wing, new Vec3(-1.01, 1, 2), 3));
        assertEquals(wing.getCenter(), DragonContact.reachablePoint(wing, wing.getCenter(), 3));
    }

    @Test
    void crystalArrowsRequireSeparationThroughoutTheFlight() {
        assertFalse(CrystalSafety.clearForShot(12, 0, 5));
        assertFalse(CrystalSafety.clearForShot(15, 0.5, 6));
        assertTrue(CrystalSafety.clearForShot(18, 0.08, 9));
        assertFalse(CrystalSafety.clearForShot(18, 0.08, Double.NaN));
    }

    @Test
    void meleeNeedsFullBlastCoverAndHealthForResidualDamage() {
        assertFalse(CrystalSafety.coveredForMelee(0.05, 20));
        assertFalse(CrystalSafety.coveredForMelee(0, 1));
        assertTrue(CrystalSafety.coveredForMelee(0, 16));
    }
}
