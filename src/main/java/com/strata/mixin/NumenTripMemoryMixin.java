package com.strata.mixin;

import com.dwinovo.numen.pathing.search.TripMemory;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.strata.navigation.TripMemoryHelper;
import it.unimi.dsi.fastutil.longs.Long2DoubleMap;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Eliminates entry-set boxing, repeated rehashing, and unbounded raised-cell growth on the server thread. */
@Mixin(value = TripMemory.class, remap = false)
abstract class NumenTripMemoryMixin {
    @Shadow @Final @Mutable private Long2DoubleOpenHashMap raised;
    @Shadow private boolean changed;

    @Inject(method = "raise(Lit/unimi/dsi/fastutil/longs/Long2DoubleMap;)Z", at = @At("HEAD"), cancellable = true)
    private void strata$fastRaise(Long2DoubleMap values, CallbackInfoReturnable<Boolean> ci) {
        if (values == null || values.isEmpty()) {
            ci.setReturnValue(false);
            return;
        }
        raised = TripMemoryHelper.prepareTarget(raised, values.size(), TripMemoryHelper.MAX_RAISED_CELLS);
        boolean updated = TripMemoryHelper.merge(raised, values, TripMemoryHelper.MAX_RAISED_CELLS);
        if (updated) {
            changed = true;
        }
        ci.setReturnValue(updated);
    }

    @WrapOperation(method = "frozen", at = @At(value = "NEW",
            target = "(Lit/unimi/dsi/fastutil/longs/Long2DoubleMap;)Lit/unimi/dsi/fastutil/longs/Long2DoubleOpenHashMap;"))
    private Long2DoubleOpenHashMap strata$fastClone(Long2DoubleMap source, Operation<Long2DoubleOpenHashMap> original) {
        if (source instanceof Long2DoubleOpenHashMap open) {
            return TripMemoryHelper.fastClone(open);
        }
        return original.call(source);
    }
}
