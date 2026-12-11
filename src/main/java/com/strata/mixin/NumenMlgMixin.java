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

    @Inject(method = "falling", at = @At("HEAD"), cancellable = true)
    private static void strata$forecastFall(NumenPlayer body, CallbackInfoReturnable<Boolean> callback) {
        callback.setReturnValue(FallRescue.of(body).needsClutch(body,
                carries(body, Items.WATER_BUCKET) || softBlock(body) != null));
    }

    @Inject(method = "clutch", at = @At("HEAD"), cancellable = true)
    private void strata$aimForExistingWater(NumenPlayer body, CallbackInfoReturnable<TaskState> callback) {
        if (FallRescue.of(body).steer(body)) {
            callback.setReturnValue(TaskState.RUNNING);
        }
    }

    @Inject(method = "stop", at = @At("HEAD"))
    private void strata$endApproach(NumenPlayer body, Task.StopReason reason, CallbackInfo callback) {
        FallRescue.of(body).clear();
    }
}
