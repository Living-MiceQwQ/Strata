package com.strata.mixin;

import com.dwinovo.numen.FailureType;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.dwinovo.numen.permission.Verdict;
import com.dwinovo.numen.task.MouseButton;
import com.dwinovo.numen.task.base.AbstractCompanionTask;
import com.dwinovo.numen.task.base.Precondition;
import com.dwinovo.numen.task.interact.InteractEntityCompanionTask;
import com.dwinovo.numen.task.interact.InteractEntityTaskRecord;
import com.dwinovo.numen.tools.Clicks;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/** Defense-in-depth: refuse denied entity attacks/interactions before walking toward the target. */
@Mixin(value = InteractEntityCompanionTask.class, remap = false)
abstract class NumenInteractEntityPermissionMixin
        extends AbstractCompanionTask<InteractEntityTaskRecord, Clicks.Pressed> {

    private NumenInteractEntityPermissionMixin(NumenPlayer player, InteractEntityTaskRecord record) {
        super(player, record);
    }

    @Inject(method = "preconditions", at = @At("RETURN"), cancellable = true)
    private void strata$precheckPermission(CallbackInfoReturnable<List<Precondition>> ci) {
        List<Precondition> checks = new ArrayList<>(ci.getReturnValue());
        checks.add(() -> {
            Entity target = r.entity.in(player.level());
            if (target == null || !target.isAlive()) return null;
            Action action = r.button == MouseButton.LEFT ? Action.attack(target) : Action.useEntity(target);
            Verdict verdict = Permission.judge(player, action);
            if (verdict.kind() == Verdict.Kind.DENY) {
                return new Precondition.Failure(verdict.reason(), FailureType.REFUSED);
            }
            return null;
        });
        ci.setReturnValue(checks);
    }
}
