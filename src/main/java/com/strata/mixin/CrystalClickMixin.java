package com.strata.mixin;

import com.dwinovo.numen.FailureType;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskRecord;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.task.MouseButton;
import com.dwinovo.numen.task.base.AbstractCompanionTask;
import com.dwinovo.numen.task.base.InReachTask;
import com.dwinovo.numen.task.interact.InteractEntityTaskRecord;
import com.strata.tactics.CrystalSafety;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Gate scripted left presses before InReachTask can start walking or issue a press.
 * A single hit cannot plan a covered approach. Only sustained attack may do that. */
@Mixin(value = InReachTask.class, remap = false)
abstract class CrystalClickMixin<R extends TaskRecord<V>, V> extends AbstractCompanionTask<R,V> {
    CrystalClickMixin(NumenPlayer player, R record) { super(player, record); }

    @Inject(method = "onTick", at = @At("HEAD"), cancellable = true)
    private void strata$guardClick(CallbackInfoReturnable<TaskState> result) {
        if (player.isCreative() || player.isSpectator()
                || !(r instanceof InteractEntityTaskRecord cmd) || cmd.button != MouseButton.LEFT) return;
        if (cmd.entity.in(player.level()) instanceof EndCrystal target && target.isAlive()
                && !CrystalSafety.safeStrike(player, target)) {
            fail("Unsafe crystal hit. Use strata.vex.attack from cover or with a ranged weapon.", FailureType.NO_PATH);
            result.setReturnValue(TaskState.FAILED);
        }
    }
}
