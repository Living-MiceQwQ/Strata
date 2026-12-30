package com.strata.mixin;

import com.strata.api.NativeLuaEntries;
import com.strata.agent.ModelContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.dwinovo.numen.api.agent.request.RuntimeState", remap = false)
abstract class NumenRuntimeStateMixin {
    @Inject(method = "xml", at = @At("RETURN"), cancellable = true)
    private void strata$boatTravelHint(CallbackInfoReturnable<String> callback) {
        callback.setReturnValue(ModelContext.runtime(NativeLuaEntries.updateModelReferences(callback.getReturnValue())));
    }

    @Inject(method = "describe", at = @At("RETURN"), cancellable = true)
    private static void strata$consistentDurability(ItemStack stack, CallbackInfoReturnable<String> callback) {
        if (stack == null || stack.isEmpty() || !stack.isDamageableItem()) {
            return;
        }
        String text = callback.getReturnValue();
        int max = stack.getMaxDamage();
        int remaining = Math.max(0, max - stack.getDamageValue());
        String suffix = " " + remaining + "/" + max;
        if (!text.contains(remaining + "/" + max) && !text.contains("[damage ")) {
            callback.setReturnValue(text + suffix);
        }
    }
}
