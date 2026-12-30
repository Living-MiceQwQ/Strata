package com.strata.mixin;

import com.strata.tactics.VexBodyControl;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.bot.ai.CrystalPvpController;

/** Preview Vex's chosen position before committing to a combo. Recheck when it actually acts. */
@Mixin(value = CrystalPvpController.class, remap = false)
abstract class VexCrystalPermissionMixin {
    @Shadow @Final private ServerPlayer bot;
    @Shadow private int cooldownLeft;
    @Shadow protected abstract BlockPos pickObsidianSpot(LivingEntity target);
    @Shadow public abstract void reset();
    @Unique private boolean strata$preview;
    @Unique private boolean strata$vetoed;

    @Unique private VexBodyControl strata$control() {
        var current = VexBodyControl.active();
        return current != null && current.controls(bot) ? current : null;
    }

    @Redirect(method = "tickDetap", at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/server/level/ServerPlayer;hasLineOfSight(Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean strata$detap(ServerPlayer actor, Entity entity) {
        var control = strata$control();
        return actor.hasLineOfSight(entity) && (control == null
                || entity instanceof EndCrystal crystal && control.canDetonate(crystal));
    }

    @Inject(method = "tickIdle", at = @At(value = "INVOKE",
            target = "Lvexbot/bot/ai/CrystalPvpController;botSafeToEngage()Z"), cancellable = true)
    private void strata$previewSeat(LivingEntity target, double distance, CallbackInfoReturnable<Boolean> cir) {
        var control = strata$control();
        if (control == null) return;
        BlockPos base;
        strata$preview = true;
        try {
            base = pickObsidianSpot(target);
        } finally {
            strata$preview = false;
        }
        if (base == null || !control.canPlaceCrystal(base)) {
            cooldownLeft = 8;
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "seedObsidian", at = @At("HEAD"), cancellable = true)
    private void strata$seed(Level level, BlockPos base, CallbackInfoReturnable<BlockPos> cir) {
        // The native candidate search normally places its chosen obsidian immediately.
        if (strata$preview) cir.setReturnValue(base);
        else if (strata$blocked(base)) cir.setReturnValue(null);
    }

    @Inject(method = "placeCrystal", at = @At("HEAD"), cancellable = true)
    private void strata$place(BlockPos base, CallbackInfoReturnable<EndCrystal> cir) {
        if (strata$blocked(base)) cir.setReturnValue(null);
    }

    @Unique private boolean strata$blocked(BlockPos base) {
        var control = strata$control();
        if (control == null) return false;
        if (!strata$vetoed && !control.canPlaceCrystal(base)) strata$vetoed = true;
        return strata$vetoed;
    }

    @Inject(method = "tickActive", at = @At("RETURN"), cancellable = true)
    private void strata$leaveCombo(LivingEntity target, double distance, CallbackInfoReturnable<Boolean> cir) {
        if (!strata$vetoed) return;
        strata$vetoed = false;
        reset();
        cooldownLeft = 8;
        cir.setReturnValue(false);
    }
}
