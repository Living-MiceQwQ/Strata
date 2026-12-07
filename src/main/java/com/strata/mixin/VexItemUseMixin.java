package com.strata.mixin;

import com.strata.tactics.TacticalSettings;
import com.strata.tactics.VexBodyControl;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import vexbot.bot.ai.BubbleWebController;
import vexbot.bot.ai.RangedController;
import vexbot.bot.ai.SwordPvpController;
import vexbot.bot.ai.WeaponSelector;

@Mixin(value = SwordPvpController.class, remap = false)
abstract class VexItemUseMixin {

    @Shadow @Final private ServerPlayer bot;

    @Redirect(method = "tickUpkeep", at = @At(value = "INVOKE", target = "Lvexbot/bot/ai/RangedController;reset()V"))
    private void strata$leavePotionUseActive(RangedController ranged) {
        if (strata$ownsBody()) {
            ranged.cancelDraw();
        } else {
            ranged.reset();
        }
    }

    @Redirect(method = "tickNoTarget", at = @At(value = "INVOKE", target = "Lvexbot/bot/ai/RangedController;reset()V"))
    private void strata$preserveIdleItemUse(RangedController ranged) {
        if (!strata$ownsBody()) {
            ranged.reset();
        } else if (!bot.getUseItem().is(Items.CROSSBOW) || !TacticalSettings.rangedEnabled()) {
            ranged.cancelDraw();
        }
    }

    @Redirect(method = "tickNoTarget", at = @At(value = "INVOKE", target = "Lvexbot/bot/ai/BubbleWebController;reset()V"))
    private void strata$resetActiveWebEscape(BubbleWebController escape) {
        if (!strata$ownsBody() || escape.isActive()) {
            escape.reset();
        }
    }

    @Redirect(method = "idle", at = @At(value = "INVOKE", target = "Lvexbot/bot/ai/WeaponSelector;selectCrossbowIfAvailable()Z"))
    private boolean strata$preloadWhenFree(WeaponSelector weapons) {
        if (strata$ownsBody() && (!TacticalSettings.rangedEnabled()
                || bot.isUsingItem() && !bot.getUseItem().is(Items.CROSSBOW))) {
            return false;
        }
        return weapons.selectCrossbowIfAvailable();
    }

    private boolean strata$ownsBody() {
        VexBodyControl control = VexBodyControl.active();
        return control != null && control.controls(bot);
    }
}
