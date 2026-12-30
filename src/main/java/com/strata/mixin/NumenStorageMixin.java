package com.strata.mixin;

import com.dwinovo.numen.api.sdk.BlockAt;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.tools.perception.ScanApi;
import com.strata.agent.LootWatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(value=ScanApi.class,remap=false)
abstract class NumenStorageMixin {
    @Inject(method="container",at=@At("HEAD"),cancellable=true)
    private static void strata$preview(ServerCall call, ScanApi.Cell args, CallbackInfoReturnable<ScanApi.Storage> ci) {
        var body = call.her();
        var pos = args.cell();
        var state = body.level().getBlockState(pos);
        var lines = LootWatch.scan(body, pos);
        if (lines != null) {
            ci.setReturnValue(new ScanApi.Storage(BlockAt.of(pos, state), lines));
            return;
        }
        // Collapse 4-sided WorldlyContainer furnace views into one status + 3-slot summary.
        if (body.level().getBlockEntity(pos) instanceof AbstractFurnaceBlockEntity furnace) {
            var data = ((FurnaceAccess) furnace).strata$dataAccess();
            int burnLeft = data.get(0);
            int cookTime = data.get(2);
            int cookTotal = data.get(3);
            String status = "status: " + (burnLeft > 0 ? "lit" : "idle")
                    + " (burn_ticks=" + burnLeft + ", cook=" + cookTime + "/" + cookTotal + ")";
            ci.setReturnValue(new ScanApi.Storage(BlockAt.of(pos, state), List.of(
                    status,
                    "input: " + describeSlot(furnace.getItem(0)),
                    "fuel: " + describeSlot(furnace.getItem(1)),
                    "output: " + describeSlot(furnace.getItem(2))
            )));
        }
    }

    private static String describeSlot(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return "empty";
        return BuiltInRegistries.ITEM.getKey(stack.getItem()) + " x" + stack.getCount();
    }
}
