package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.mixin.VexSwordPvpAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemUseAnimation;

/** Sample only between native ticks. A stance never renews the pursuit budget. */
enum NativeAction {
    NONE, MANEUVER, AIRBORNE, ITEM_USE, HEALING, COMBO, WEB, CONSTRUCTION, RECOVERY;

    boolean committed() {
        return this != NONE && this != MANEUVER;
    }

    static NativeAction current(NumenPlayer body, VexSwordPvpAccess ai) {
        if (!body.onGround() && !body.isInWater() && !body.isPassenger()) return AIRBORNE;
        boolean using = body.isUsingItem();
        // A raised shield or braced spear can be held indefinitely. A real spear combo
        // still wins below, even if it happens to use the same held item.
        if (using && body.getUseItem().getUseAnimation() != ItemUseAnimation.BLOCK
                && !body.getUseItem().has(DataComponents.KINETIC_WEAPON)) return ITEM_USE;
        var heal = ai.strata$healing();
        if (heal.isHealing() || heal.isAirHealing()
                || ai.strata$potion().isSplashing()) return HEALING;
        if (ai.strata$crystalPvp().isExecuting() || ai.strata$anchorPvp().isExecuting()
                || ai.strata$mace().isExecuting() || ai.strata$elytraMace().isExecuting()
                || ai.strata$tridentMace().isExecuting() || ai.strata$spearMace().isExecuting()
                || ai.strata$windBurstElytra().isExecuting() || ai.strata$elytraSpear().isExecuting()
                || ai.strata$rocketlessElytra().isExecuting() || ai.strata$spearDash().isExecuting()
                || ai.strata$riptideChase().isExecuting() || ai.strata$pearlCatch().isExecuting()
                || ai.strata$cart().isExecuting() || ai.strata$swapTechniques().isExecuting()
                || ai.strata$enderPearl().isThrowPending() || ai.strata$crossbowCharge().isCharging()
                || NativeSignals.combo(ai)) return COMBO;
        if (ai.strata$webDrain().isExecuting() || ai.strata$predictionWeb().isExecuting()
                || ai.strata$headWeb().isExecuting() || ai.strata$cobwebTrap().isPlacing()
                || ai.strata$bubbleWeb().isActive() || NativeSignals.web(ai)) return WEB;
        if (ai.strata$fireEscape().isActive() || ai.strata$mending().isMending()
                || NativeSignals.recovery(ai)) return RECOVERY;
        if (ai.strata$tunnel().isActive() || ai.strata$scaffold().isActive()) return CONSTRUCTION;
        if (using || heal.isRetreating()
                || ai.strata$strafe().isBursting() || ai.strata$crystalPvp().isRepositioning()
                || NativeSignals.maneuver(ai)) return MANEUVER;
        return NONE;
    }
}
