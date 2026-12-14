package com.strata.mixin;

import com.strata.tactics.CombatTargets;
import com.strata.tactics.DragonContact;
import com.strata.tactics.VexBodyControl;
import com.strata.tactics.VexTargeting;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.EffectiveSettings;
import vexbot.bot.ai.PathFollower;
import vexbot.bot.ai.RangedController;
import vexbot.bot.ai.SwordPvpController;
import vexbot.util.BotCommands;
import vexbot.util.BotMath;

@Mixin(value = SwordPvpController.class, remap = false)
abstract class VexSwordTargetingMixin {

    @Shadow @Final private ServerPlayer bot;
    @Shadow private LivingEntity target;
    @Shadow @Final private RangedController rangedController;
    @Shadow @Final private PathFollower pathFollower;

    @Inject(method = "tickSpecials", at = @At("HEAD"), cancellable = true)
    private void strata$waitForOpenShell(CallbackInfoReturnable<Boolean> callback) {
        VexBodyControl control = VexBodyControl.active();
        if (control != null && control.controls(bot) && CombatTargets.of(target) == CombatTargets.HOLD) {
            rangedController.cancelDraw();
            pathFollower.reset();
            control.stopMovement();
            callback.setReturnValue(true);
        }
    }

    @Redirect(method = {"tickReadAndEscape", "tryAttack", "canSwingAt", "critSwingNow"},
            at = @At(value = "INVOKE", remap = true,
                    target = "Lnet/minecraft/server/level/ServerPlayer;distanceTo(Lnet/minecraft/world/entity/Entity;)F"))
    private float strata$distanceToStrikingSurface(ServerPlayer player, Entity entity) {
        DragonContact contact = strata$contact(entity);
        return contact == null ? player.distanceTo(entity) : contact.distance();
    }

    @Redirect(method = {"tryAttack", "canSwingAt", "critSwingNow"},
            at = @At(value = "INVOKE", remap = true,
                    target = "Lnet/minecraft/server/level/ServerPlayer;hasLineOfSight(Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean strata$seesStrikingSurface(ServerPlayer player, Entity entity) {
        return strata$contact(entity) != null || player.hasLineOfSight(entity);
    }

    @Inject(method = "isFacingTarget", at = @At("HEAD"), cancellable = true)
    private void strata$faceVisibleDragonPart(CallbackInfoReturnable<Boolean> callback) {
        if (strata$contact(target) != null) {
            callback.setReturnValue(true);
        }
    }

    @Redirect(method = {"tickSpecials", "critSwingNow", "doAxeFlick"},
            at = @At(value = "INVOKE", remap = true,
                    target = "Lnet/minecraft/server/level/ServerPlayer;attack(Lnet/minecraft/world/entity/Entity;)V"))
    private void strata$strikeDragonPart(ServerPlayer player, Entity entity) {
        if (!(entity instanceof EnderDragon) || !strata$ownsTarget(entity)) {
            player.attack(entity);
        } else {
            strata$strikeVisiblePart(entity);
        }
    }

    @Redirect(method = "orientAndSwing", at = @At(value = "INVOKE", remap = true,
            target = "Lvexbot/util/BotCommands;attackOnce(Lnet/minecraft/server/MinecraftServer;Ljava/lang/String;)V"))
    private void strata$clickDragonPart(MinecraftServer server, String name) {
        if (!(target instanceof EnderDragon) || !strata$ownsTarget(target)) {
            BotCommands.attackOnce(server, name);
        } else if (strata$strikeVisiblePart(target)) {
            bot.swing(InteractionHand.MAIN_HAND);
        }
    }

    @Unique
    private boolean strata$strikeVisiblePart(Entity entity) {
        DragonContact contact = strata$contact(entity);
        if (contact == null) {
            return false;
        }
        Vec3 offset = contact.point().subtract(bot.getEyePosition());
        float[] angles = BotMath.overheadSafeAngles(bot.getYHeadRot(), offset.x, offset.y, offset.z);
        bot.setYRot(angles[0]);
        bot.setYHeadRot(angles[0]);
        bot.setYBodyRot(angles[0]);
        bot.setXRot(angles[1]);
        bot.attack(contact.part());
        return true;
    }

    @Unique
    private DragonContact strata$contact(Entity entity) {
        return strata$ownsTarget(entity) ? VexBodyControl.active().dragonContact(bot) : null;
    }

    @Unique
    private boolean strata$ownsTarget(Entity entity) {
        VexBodyControl control = VexBodyControl.active();
        return control != null && control.controls(bot) && entity != null && control.target() == entity;
    }

    @Inject(method = "findTarget", at = @At("HEAD"), cancellable = true)
    private void strata$targetForOwnedTick(CallbackInfoReturnable<LivingEntity> callback) {
        VexBodyControl control = VexBodyControl.active();
        if (control != null && control.controls(bot) && !control.usesNativeOrders()) {
            callback.setReturnValue(control.target());
        }
    }

    @Inject(method = "findTarget", at = @At("RETURN"), cancellable = true)
    private void strata$checkNativeTarget(CallbackInfoReturnable<LivingEntity> callback) {
        VexBodyControl control = VexBodyControl.active();
        if (control != null && control.controls(bot) && control.usesNativeOrders()) {
            callback.setReturnValue(control.acceptNativeTarget(callback.getReturnValue()));
        }
    }

    @Redirect(method = "findAutoTarget", at = @At(value = "INVOKE", target = "Lvexbot/EffectiveSettings;targetMobs()Z"))
    private boolean strata$searchForThreats(EffectiveSettings settings) {
        return VexTargeting.selectingForNumen() || settings.targetMobs();
    }

    @Redirect(method = "findAutoTarget", at = @At(value = "INVOKE", target = "Lvexbot/EffectiveSettings;targetPlayers()Z"))
    private boolean strata$players(EffectiveSettings settings) {
        return !VexTargeting.selectingForNumen() && settings.targetPlayers();
    }

    @Redirect(method = "findAutoTarget", at = @At(value = "INVOKE", target = "Lvexbot/EffectiveSettings;targetBots()Z"))
    private boolean strata$bots(EffectiveSettings settings) {
        return !VexTargeting.selectingForNumen() && settings.targetBots();
    }

    @Inject(method = "lambda$findAutoTarget$3", at = @At("RETURN"), cancellable = true)
    private static void strata$admitMob(Mob mob, CallbackInfoReturnable<Boolean> callback) {
        if (callback.getReturnValue() && !VexTargeting.permitsMob(mob)) {
            callback.setReturnValue(false);
        }
    }
}
