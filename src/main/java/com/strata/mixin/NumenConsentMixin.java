package com.strata.mixin;

import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.ConsentItem;
import com.dwinovo.numen.api.permission.Permission;
import com.dwinovo.numen.api.sdk.Pending;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.permission.Verdict;
import com.strata.agent.ConsentDelegation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Explicit SDK consents and ASK-level actions.
 * Rule edits always escalate to the human owner; other requests use monotonic parent delegation.
 */
@Mixin(value = ServerCall.class, remap = false)
abstract class NumenConsentMixin {
    @Inject(method = "consent", at = @At("HEAD"), cancellable = true)
    private void strata$consent(ConsentItem item, CallbackInfoReturnable<Pending<Void>> result) {
        ServerCall self = (ServerCall) (Object) this;
        if (ConsentDelegation.parentCanApproveConsent(self, item)) {
            result.setReturnValue(Pending.of(null));
        }
    }

    @Inject(method = "authorize", at = @At("HEAD"), cancellable = true)
    private void strata$authorize(Action action, CallbackInfoReturnable<Pending<Void>> result) {
        ServerCall self = (ServerCall) (Object) this;
        var her = self.her();
        if (her == null || action == null) return;
        Verdict childVerdict = Permission.gateFor(her).judge(action, her.level());
        if (childVerdict.kind() == Verdict.Kind.ASK && ConsentDelegation.parentCanApproveAction(her, action)) {
            result.setReturnValue(Pending.of(null));
        }
    }
}
