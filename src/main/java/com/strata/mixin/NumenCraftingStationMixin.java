package com.strata.mixin;

import com.dwinovo.numen.FailureType;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.task.base.InReachTask;
import com.dwinovo.numen.task.interact.InteractAtCompanionTask;
import com.dwinovo.numen.task.interact.InteractAtTaskRecord;
import com.dwinovo.numen.tools.Clicks;
import com.llamalad7.mixinextras.sugar.Local;
import com.strata.api.CraftingStationApi;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = InteractAtCompanionTask.class, remap = false)
abstract class NumenCraftingStationMixin extends InReachTask<InteractAtTaskRecord, Clicks.Pressed> {
    NumenCraftingStationMixin(NumenPlayer body, InteractAtTaskRecord record) {
        super(body, record);
    }

    @Inject(method = "act", at = @At(value = "INVOKE", remap = true,
            target = "Lcom/dwinovo/numen/api/entity/Mouse;intents(Lnet/minecraft/world/phys/HitResult;Z)Ljava/util/List;"),
            cancellable = true)
    private void strata$requireTheCraftingTable(CallbackInfoReturnable<TaskState> callback, @Local HitResult hit) {
        if (!CraftingStationApi.OPEN.equals(r.getToolName())) {
            return;
        }
        if (hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK && block.getBlockPos().equals(r.aim)
                && player.level().getBlockState(r.aim).is(Blocks.CRAFTING_TABLE)) {
            return;
        }
        fail("Could not reach the crafting table at " + r.aim.toShortString(), FailureType.OUT_OF_REACH);
        callback.setReturnValue(TaskState.FAILED);
    }
}
