package com.strata.mixin;

import com.dwinovo.numen.api.combat.Aim;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.tactics.VexBodyControl;
import com.strata.tactics.CombatTargets;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.bot.ai.RangedController;

@Mixin(value = RangedController.class, remap = false)
abstract class VexRangedAimMixin {
    @Unique private static final int FULL_DRAW_TICKS = 20;
    @Shadow @Final private ServerPlayer bot;

    @Inject(method = "aimAtTarget", at = @At("HEAD"), cancellable = true)
    private void strata$aimValidatedShot(LivingEntity target, CallbackInfo callback) {
        Aim aim = strata$shotAim(target);
        if (aim != null && bot instanceof NumenPlayer body) {
            body.look().at(aim.lookPoint());
            callback.cancel();
        }
    }

    @Inject(method = "isFacingTarget", at = @At("HEAD"), cancellable = true)
    private void strata$allowBallisticLead(LivingEntity target, float tolerance,
                                           CallbackInfoReturnable<Boolean> callback) {
        VexBodyControl control = VexBodyControl.active();
        if (control != null && control.controls(bot) && CombatTargets.of(target) != CombatTargets.NORMAL) {
            callback.setReturnValue(false);
            return;
        }
        Aim aim = strata$shotAim(target);
        if (aim != null) {
            boolean fullyDrawn = !bot.getUseItem().is(Items.BOW) || bot.getTicksUsingItem() >= FULL_DRAW_TICKS;
            callback.setReturnValue(fullyDrawn && aim.aligned(bot.getViewVector(1.0f)));
        } else if (control != null && control.controls(bot) && target instanceof EnderDragon) {
            callback.setReturnValue(false);
        }
    }

    @Unique
    private Aim strata$shotAim(LivingEntity target) {
        VexBodyControl control = VexBodyControl.active();
        return control == null ? null : control.shotAim(bot, target);
    }
}
