package com.strata.mixin;

import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Actor;
import com.dwinovo.numen.api.permission.Gate;
import com.dwinovo.numen.permission.Verdict;
import com.dwinovo.numen.permission.Verb;
import com.strata.agent.Abilities;
import com.strata.agent.AgentAccess;
import com.strata.tactics.PlayerCombat;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Gate.class, remap = false)
abstract class AgentGateMixin {
    @Shadow @Final private Actor actor;
    @Inject(method = "decide", at = @At("HEAD"), cancellable = true)
    private void strata$restrict(Action action, @Coerce Object facts, CallbackInfoReturnable<Verdict> ci) {
        // Recheck even on an older pathfinding snapshot, including after admin off.
        if (action.kind() == Verb.ATTACK
                && action.entity() instanceof net.minecraft.server.level.ServerPlayer player) {
            if (Abilities.limits(actor.id()).contains("combat")) {
                ci.setReturnValue(Verdict.deny("Subagent restriction: combat"));
                return;
            }
            String reason = PlayerCombat.denial(actor.id(), actor.owner(), player);
            ci.setReturnValue(reason != null ? Verdict.deny(reason) : Verdict.allow());
            return;
        }
        if ((action.kind() == Verb.BREAK && PlayerCombat.unrestrictedBreak(actor.id()))
                || AgentAccess.enabled(actor.owner(), actor.id())) {
            ci.setReturnValue(Verdict.allow());
            return;
        }
        var denied = Abilities.limits(actor.id());
        if (denied.isEmpty()) return;
        String capability = switch (action.kind()) {
            case BREAK -> "break";
            case PLACE -> "place";
            case COMMAND -> "commands";
            case ATTACK -> "combat";
            default -> "";
        };
        if (denied.contains(capability)) ci.setReturnValue(Verdict.deny("Subagent restriction: " + capability));
    }
}
