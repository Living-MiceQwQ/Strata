package com.strata.mixin;

import com.dwinovo.numen.api.entity.BodyAction;
import com.dwinovo.numen.nav.NavText;
import com.dwinovo.numen.pathing.api.Outcome;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import java.util.ArrayList;
import java.util.List;

/** Compact the native action objects before formatting. Never parse model or player text. */
@Mixin(value=NavText.class,remap=false)
abstract class NumenNavTextMixin {
    @Inject(method="failure", at=@At("RETURN"), cancellable=true)
    private static void strata$reason(Outcome outcome, com.dwinovo.numen.api.entity.NumenPlayer body,
            net.minecraft.core.BlockPos start, net.minecraft.core.BlockPos end,
            com.dwinovo.numen.pathing.spec.RouteSpec spec, List<net.minecraft.world.item.Item> materials,
            CallbackInfoReturnable<String> result) {
        String reason = switch (outcome) {
            case Outcome.OutOfBudget ignored -> "search_budget_exhausted";
            case Outcome.Unloaded ignored -> "unloaded";
            case Outcome.OverAlterBudget ignored -> "change_budget_exhausted";
            case Outcome.NoRoute ignored -> "no_path";
            default -> null;
        };
        if (reason != null) result.setReturnValue(reason + ": " + result.getReturnValue());
    }

    @WrapMethod(method="actions")
    private static String strata$actions(List<BodyAction> actions,Operation<String> original) {
        return com.strata.navigation.NavActionFolder.fold(actions, original::call);
    }
}
