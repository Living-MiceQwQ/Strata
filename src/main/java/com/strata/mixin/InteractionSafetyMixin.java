package com.strata.mixin;

import com.dwinovo.numen.act.Interaction;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.FailureType;
import com.strata.tactics.CrystalSafety;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.phys.EntityHitResult;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A scripted press may land on a different entity than the requested one. */
@Mixin(value=Interaction.class, remap=false)
abstract class InteractionSafetyMixin {
    @Shadow @Final private NumenPlayer player;
    @Shadow private boolean hardFail;
    @Shadow private String failReason;
    @Shadow private FailureType failType;

    @Inject(method="fireAttackEntity", at=@At(value="INVOKE",
            target="Lcom/dwinovo/numen/api/entity/Mouse;attack()Lcom/dwinovo/numen/api/entity/Mouse$Blow;"), cancellable=true)
    private void strata$verify(CallbackInfoReturnable<Boolean> result) {
        if (player.isCreative() || player.isSpectator()) return;
        if (player.mouse().pick() instanceof EntityHitResult hit && hit.getEntity() instanceof EndCrystal crystal
                && !CrystalSafety.safeStrike(player, crystal)) {
            hardFail = true;
            failType = FailureType.REFUSED;
            failReason = "Unsafe crystal at crosshair. Reposition behind cover.";
            result.setReturnValue(false);
        }
    }
}
