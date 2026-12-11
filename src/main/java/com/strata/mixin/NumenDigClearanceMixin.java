package com.strata.mixin;

import com.dwinovo.numen.act.BlockDigger;
import com.dwinovo.numen.api.entity.BodyAction;
import com.dwinovo.numen.api.entity.Mouse;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.strata.navigation.ClearanceTools;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Consumer;

@Mixin(value = BlockDigger.class, remap = false)
abstract class NumenDigClearanceMixin {
    @Shadow @Final private NumenPlayer player;

    @WrapOperation(method = "digStep", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lcom/dwinovo/numen/api/entity/Mouse;dig()Lcom/dwinovo/numen/api/entity/Mouse$Strike;"))
    private Mouse.Strike strata$checkClearanceTool(Mouse mouse, Operation<Mouse.Strike> strike,
                                                  @Local(argsOnly = true) BlockPos target,
                                                  @Local(ordinal = 1) BlockPos effective,
                                                  @Local(argsOnly = true) Consumer<BodyAction> recordAction) {
        if (target.equals(effective)) {
            return strike.call(mouse);
        }
        return ClearanceTools.dig(player, effective, recordAction, () -> strike.call(mouse));
    }
}
