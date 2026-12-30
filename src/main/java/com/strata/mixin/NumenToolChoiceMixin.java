package com.strata.mixin;

import com.dwinovo.numen.api.entity.DigTime;
import com.dwinovo.numen.pathing.plan.BodySnapshot;
import com.dwinovo.numen.pathing.plan.ToolChoice;
import com.strata.navigation.ToolSelection;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(value = ToolChoice.class, remap = false)
abstract class NumenToolChoiceMixin {
    @Shadow @Final private BodySnapshot body;
    @Shadow @Final private List<ItemStack> inventory;
    @Shadow @Final private double[] efficiency;
    @Shadow @Final private double handEfficiency;

    @Inject(method = "choose", at = @At("RETURN"), cancellable = true)
    private void strata$preserveDurability(BlockState state, CallbackInfoReturnable<ToolChoice.Pick> ci) {
        if (body.creative()) return;
        ToolChoice.Pick original = ci.getReturnValue();
        int chosen = ToolSelection.chooseSlot(inventory, state, original.slot());
        if (chosen == original.slot()) return;
        ItemStack stack = chosen < 0 ? ItemStack.EMPTY : inventory.get(chosen);
        double eff = chosen < 0 ? handEfficiency : efficiency[chosen];
        int floorTicks = DigTime.ticks(body.mining(), false, stack, eff, state, false, true);
        ci.setReturnValue(new ToolChoice.Pick(chosen, stack, floorTicks));
    }
}
