package com.strata.mixin;

import com.dwinovo.numen.FailureType;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.task.base.InReachTask;
import com.dwinovo.numen.task.interact.InteractAtCompanionTask;
import com.dwinovo.numen.task.interact.InteractAtTaskRecord;
import com.dwinovo.numen.tools.Clicks;
import com.strata.agent.ActionEffects;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=InteractAtCompanionTask.class, remap=false)
abstract class BlockPressMixin extends InReachTask<InteractAtTaskRecord,Clicks.Pressed> {
    BlockPressMixin(NumenPlayer body, InteractAtTaskRecord record) { super(body, record); }

    @Inject(method="act", at=@At(value="INVOKE",
            target="Lcom/dwinovo/numen/api/entity/Mouse;pick()Lnet/minecraft/world/phys/HitResult;"), cancellable=true)
    private void strata$checkHand(CallbackInfoReturnable<TaskState> result) {
        if (r.item != null && !player.getMainHandItem().is(r.item)) {
            fail("Requested item is no longer in hand after approach. Check inventory.",FailureType.REFUSED);
            result.setReturnValue(TaskState.FAILED);
            return;
        }
        strata$diagnoseAim();
    }

    @Unique
    private void strata$diagnoseAim() {
        BlockPos aim = r.aim;
        if (aim == null || !player.level().hasChunkAt(aim)) return;
        var level = player.level();
        var state = level.getBlockState(aim);
        var fluid = level.getFluidState(aim);
        var held = player.getMainHandItem();
        HitResult hit = player.mouse().pick();
        if (hit instanceof BlockHitResult bhr && bhr.getType() == HitResult.Type.BLOCK
                && !bhr.getBlockPos().equals(aim)) {
            var hitState = level.getBlockState(bhr.getBlockPos());
            String hitName = BuiltInRegistries.BLOCK.getKey(hitState.getBlock()).toString();
            ActionEffects.recordClickDiagnosis(r.publicId(), "obstructed",
                    "Crosshair hit " + hitName + " at " + bhr.getBlockPos().toShortString()
                            + " instead of aimed " + aim.toShortString(),
                    "Move to a clearer vantage point or clear the obstructing block.");
            return;
        }
        if (!fluid.isEmpty() && held.is(Items.BUCKET)) {
            if (!fluid.isSource()) {
                ActionEffects.recordClickDiagnosis(r.publicId(), "not_fluid_source",
                        "Aimed fluid at " + aim.toShortString() + " is flowing (not a level=0 source)",
                        "Aim at a level=0 source block (check cluster.source_pos from numen.scan.blocks).");
                return;
            }
            var eye = player.getEyePosition();
            var ray = level.clip(new ClipContext(eye, Vec3.atCenterOf(aim),
                    ClipContext.Block.OUTLINE, ClipContext.Fluid.SOURCE_ONLY, player));
            if (ray.getType() == HitResult.Type.BLOCK && !ray.getBlockPos().equals(aim)) {
                var hitState = level.getBlockState(ray.getBlockPos());
                String hitName = BuiltInRegistries.BLOCK.getKey(hitState.getBlock()).toString();
                ActionEffects.recordClickDiagnosis(r.publicId(), "obstructed",
                        "Fluid source at " + aim.toShortString() + " is blocked by "
                                + hitName + " at " + ray.getBlockPos().toShortString(),
                        "Reposition with an unobstructed line of sight to the fluid surface.");
            } else {
                ActionEffects.recordClickDiagnosis(r.publicId(), "fluid_not_scooped",
                        "Bucket could not scoop fluid source at " + aim.toShortString(),
                        "Move closer or level with the fluid surface with clear sight.");
            }
            return;
        }
        if (state.isAir() && !(held.getItem() instanceof BlockItem)) {
            ActionEffects.recordClickDiagnosis(r.publicId(), "target_is_air",
                    "Target cell " + aim.toShortString() + " is air (no block or container there)",
                    "Verify the block or container exists at this coordinate before interacting.");
        }
    }
}
