package com.strata.mixin;

import com.dwinovo.numen.api.combat.Flight;
import com.dwinovo.numen.api.combat.Handling;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.task.combat.VanillaRanged;
import com.strata.tactics.RangedTactics;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Raises bow/crossbow ballistic range to vanilla full-draw capability instead of hardcoded 32 blocks. */
@Mixin(value = VanillaRanged.class, remap = false)
abstract class NumenRangedRangeMixin {
    @Unique
    private static final Handling STRATA$HANDLING = new Handling(
            RangedTactics.MIN_BOW_RANGE, RangedTactics.IDEAL_BOW_RANGE, RangedTactics.MAX_BOW_RANGE);

    @Inject(method = "handling", at = @At("HEAD"), cancellable = true)
    private void strata$extendedHandling(NumenPlayer body, ItemStack stack, CallbackInfoReturnable<Handling> ci) {
        ci.setReturnValue(STRATA$HANDLING);
    }

    @Inject(method = "flight", at = @At("HEAD"), cancellable = true)
    private void strata$fullDrawBowFlight(NumenPlayer body, ItemStack stack, CallbackInfoReturnable<Flight> ci) {
        if (stack.getItem() instanceof CrossbowItem) {
            return;
        }
        // Full 20-tick draw speed (3.0) so long-range ballistic solutions match actual arrow reach.
        ci.setReturnValue(new Flight.Arc(3.0, 0.05, 0.99, 0.5, true));
    }
}
