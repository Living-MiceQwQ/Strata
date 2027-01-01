package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskState;
import com.strata.navigation.FallRescue;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.dwinovo.numen.task.chain.MLGChain", remap = false)
abstract class NumenMlgMixin {
    @Shadow private static boolean carries(NumenPlayer body, Item item) { throw new AssertionError(); }
    @Shadow private static Item softBlock(NumenPlayer body) { throw new AssertionError(); }
    @Shadow private net.minecraft.core.BlockPos placed;
    @Shadow private int reclaimTicks;

    @Inject(method="describe", at=@At("HEAD"), cancellable=true)
    private void strata$describeRescue(CallbackInfoReturnable<String> callback) {
        callback.setReturnValue("坠落时寻找安全落点，按需用水、缓冲方块、鞘翅或末影珍珠自救。战斗中仅在判断将致死时介入。");
    }

    @Inject(method = "falling", at = @At("HEAD"), cancellable = true)
    private static void strata$forecastFall(NumenPlayer body, CallbackInfoReturnable<Boolean> callback) {
        callback.setReturnValue(FallRescue.of(body).needsClutch(body,
                carries(body, Items.WATER_BUCKET), softBlock(body) != null));
    }

    @Inject(method = "clutch", at = @At("HEAD"), cancellable = true)
    private void strata$aimForExistingWater(NumenPlayer body, CallbackInfoReturnable<TaskState> callback) {
        if (FallRescue.of(body).steer(body)) {
            callback.setReturnValue(TaskState.RUNNING);
        }
    }

    @Inject(method = "clutch", at = @At("RETURN"))
    private void strata$trackWaterPlaced(NumenPlayer body, CallbackInfoReturnable<TaskState> callback) {
        if (placed != null && reclaimTicks > 0) {
            FallRescue.of(body).markWaterReclaiming(body);
        }
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void strata$trackWaterReclaim(NumenPlayer body, CallbackInfoReturnable<TaskState> callback) {
        if (placed != null && reclaimTicks > 0) {
            FallRescue.of(body).markWaterReclaiming(body);
        }
    }

    @Inject(method = "stop", at = @At("HEAD"))
    private void strata$endApproach(NumenPlayer body, Task.StopReason reason, CallbackInfo callback) {
        FallRescue rescue = FallRescue.of(body);
        rescue.clear(body);
        if (placed == null) {
            rescue.clearWaterReclaiming();
        }
    }
}
