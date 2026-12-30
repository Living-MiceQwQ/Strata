package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.dwinovo.numen.api.sdk.Pending;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.permission.Verdict;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import com.dwinovo.numen.tools.Clicks;
import com.dwinovo.numen.tools.interact.UseApi;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Pre-move permission gate for single-press interactions so denied targets fail in place. */
@Mixin(value = UseApi.class, remap = false)
abstract class NumenUsePermissionMixin {

    @Unique
    private static final ThreadLocal<Boolean> STRATA$CONSENTED = ThreadLocal.withInitial(() -> Boolean.FALSE);

    @Inject(method = "hit", at = @At("HEAD"), cancellable = true)
    private static void strata$gateHit(ServerCall call, UseApi.Hit args,
                                       CallbackInfoReturnable<Pending<Clicks.Pressed>> ci) {
        if (STRATA$CONSENTED.get()) return;
        var target = args.target();
        Action action;
        if (target.cell() != null) {
            BlockPos pos = target.cell();
            if (!call.her().level().hasChunkAt(pos)) return;
            BlockState state = call.her().level().getBlockState(pos);
            action = Action.breakBlock(pos, state);
        } else {
            Entity entity = call.entity(target.entity());
            action = Action.attack(entity);
        }
        strata$gate(call, action, () -> UseApi.hit(call, args), ci);
    }

    @Inject(method = "entity", at = @At("HEAD"), cancellable = true)
    private static void strata$gateEntity(ServerCall call, UseApi.OnEntity args,
                                          CallbackInfoReturnable<Pending<Clicks.Pressed>> ci) {
        if (STRATA$CONSENTED.get()) return;
        Entity entity = call.entity(args.entity());
        strata$gate(call, Action.useEntity(entity), () -> UseApi.entity(call, args), ci);
    }

    @Inject(method = "block", at = @At("HEAD"), cancellable = true)
    private static void strata$gateBlock(ServerCall call, UseApi.Block args,
                                         CallbackInfoReturnable<Pending<Clicks.Pressed>> ci) {
        if (STRATA$CONSENTED.get()) return;
        BlockPos pos = args.cell();
        if (!call.her().level().hasChunkAt(pos)) return;
        BlockState state = call.her().level().getBlockState(pos);
        strata$gate(call, Action.useBlock(pos, state), () -> UseApi.block(call, args), ci);
    }

    @Unique
    private static void strata$gate(ServerCall call, Action action,
                                    java.util.function.Supplier<Pending<Clicks.Pressed>> proceed,
                                    CallbackInfoReturnable<Pending<Clicks.Pressed>> ci) {
        NumenPlayer body = call.her();
        Verdict verdict = Permission.judge(body, action);
        if (verdict.kind() == Verdict.Kind.DENY) {
            ci.setReturnValue(Pending.failed(new ApiError(ErrorKind.DENIED, verdict.reason(), null)));
            return;
        }
        if (verdict.kind() == Verdict.Kind.ASK) {
            // Authorize in place BEFORE walking or placing blocks.
            Pending<Void> consent = call.authorize(action);
            if (consent != null) {
                ci.setReturnValue(consent.thenWait(ignored -> {
                    STRATA$CONSENTED.set(Boolean.TRUE);
                    try {
                        return proceed.get();
                    } finally {
                        STRATA$CONSENTED.set(Boolean.FALSE);
                    }
                }));
            }
        }
    }
}
