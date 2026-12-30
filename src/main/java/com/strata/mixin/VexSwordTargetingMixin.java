package com.strata.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.strata.tactics.StrikePoint;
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
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vexbot.EffectiveSettings;
import vexbot.bot.ai.SwordPvpController;
import vexbot.util.BotCommands;
import vexbot.util.BotMath;

import java.util.function.Predicate;

@Mixin(value = SwordPvpController.class, remap = false)
abstract class VexSwordTargetingMixin {

    @Shadow @Final private ServerPlayer bot;
    @Shadow private LivingEntity target;

    // AttackRoute accounts for Numen's edits. Native tunnels would bypass its ledger.
    @ModifyExpressionValue(method = "tickSpecials", at = @At(value = "INVOKE",
            target = "Lvexbot/EffectiveSettings;mineToTarget()Z"), require = 1, allow = 1)
    private boolean strata$routeDiggingThroughNumen(boolean enabled) {
        var control = VexBodyControl.active();
        return enabled && (control == null || !control.controls(bot));
    }

    @Inject(method = "tickUpkeep", at = @At("HEAD"), cancellable = true)
    private void strata$pendingShot(CallbackInfoReturnable<Boolean> result) {
        var control = VexBodyControl.active();
        if (control != null && control.controls(bot) && bot instanceof com.dwinovo.numen.api.entity.NumenPlayer body
                && com.strata.tactics.ShellShot.of(body).tick(control, (VexSwordPvpAccess) (Object) this, target))
            result.setReturnValue(true);
    }

    @Inject(method = {"craftPlanksFromLogs", "craftWindChargesFromBreezeRods"}, at = @At("HEAD"), cancellable = true)
    private void strata$disableAutoCrafting(org.spongepowered.asm.mixin.injection.callback.CallbackInfo callback) {
        if (bot instanceof com.dwinovo.numen.api.entity.NumenPlayer) {
            callback.cancel();
        }
    }

    // 3.4 measures reach from the eye to the actual hitbox. Only the dragon needs a different box.
    @Inject(method = "reachDist", at = @At("HEAD"), cancellable = true)
    private void strata$dragonReach(LivingEntity entity, CallbackInfoReturnable<Double> result) {
        DragonContact contact = strata$contact(entity);
        if (contact != null) result.setReturnValue((double) contact.distance());
    }

    @Inject(method = "lookReaches", at = @At("HEAD"), cancellable = true)
    private void strata$dragonAim(LivingEntity entity, CallbackInfoReturnable<Boolean> result) {
        if (entity instanceof EnderDragon && strata$ownsTarget(entity)) {
            result.setReturnValue(strata$contact(entity) != null);
        }
    }

    @Redirect(method = {"tickReadAndEscape", "critSwingNow"},
            at = @At(value = "INVOKE", remap = true,
                    target = "Lnet/minecraft/server/level/ServerPlayer;distanceTo(Lnet/minecraft/world/entity/Entity;)F"))
    private float strata$distanceToStrikingSurface(ServerPlayer player, Entity entity) {
        DragonContact contact = strata$contact(entity);
        if (contact != null) return contact.distance();
        Vec3 point = !(entity instanceof ServerPlayer) && strata$ownsTarget(entity) ? StrikePoint.melee(player,entity) : null;
        return point == null ? player.distanceTo(entity) : (float)player.getEyePosition().distanceTo(point);
    }

    @Redirect(method = {"tryAttack", "canSwingAt", "critSwingNow"},
            at = @At(value = "INVOKE", remap = true,
                    target = "Lnet/minecraft/server/level/ServerPlayer;hasLineOfSight(Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean strata$seesStrikingSurface(ServerPlayer player, Entity entity) {
        return strata$contact(entity) != null || (!(entity instanceof ServerPlayer) && strata$ownsTarget(entity)
                ? StrikePoint.visible(player,entity) : player.hasLineOfSight(entity));
    }

    @Inject(method = "isFacingTarget", at = @At("HEAD"), cancellable = true)
    private void strata$faceVisibleDragonPart(CallbackInfoReturnable<Boolean> callback) {
        if (strata$ownsTarget(target) && bot instanceof com.dwinovo.numen.api.entity.NumenPlayer body
                && !(target instanceof EnderDragon) && !(target instanceof ServerPlayer) && !body.isUsingItem()) {
            Vec3 point = StrikePoint.melee(body,target);
            if (point != null) {
                body.look().at(point);
                callback.setReturnValue(body.mouse().pick() instanceof net.minecraft.world.phys.EntityHitResult hit
                        && hit.getEntity() == target);
                return;
            }
        }
        if (strata$contact(target) != null) {
            callback.setReturnValue(true);
        }
    }

    // SwordTrade uses tradeAttack/tradeFlick directly. ServerPlayer.attack still checks the
    // ordered target and permissions in VexPlayerPermissionMixin without retiming the swing.
    @Redirect(method = {"tickSpecials", "critSwingNow", "doAxeFlick"},
            at = @At(value = "INVOKE", remap = true,
                    target = "Lnet/minecraft/server/level/ServerPlayer;attack(Lnet/minecraft/world/entity/Entity;)V"))
    private void strata$strikeDragonPart(ServerPlayer player, Entity entity) {
        if (!(entity instanceof EnderDragon) || !strata$ownsTarget(entity)) {
            if (!(entity instanceof ServerPlayer) && strata$ownsTarget(entity)
                    && player instanceof com.dwinovo.numen.api.entity.NumenPlayer body) {
                Vec3 point = StrikePoint.melee(body,entity);
                if (point == null) return;
                body.look().at(point);
                if (!(body.mouse().pick() instanceof net.minecraft.world.phys.EntityHitResult hit) || hit.getEntity()!=entity) return;
            }
            player.attack(entity);
        } else {
            strata$strikeVisiblePart(entity);
        }
    }

    @Redirect(method = "orientAndSwing", at = @At(value = "INVOKE", remap = true,
            target = "Lvexbot/util/BotCommands;attackOnce(Lnet/minecraft/server/MinecraftServer;Ljava/lang/String;)V"))
    private void strata$clickDragonPart(MinecraftServer server, String name) {
        if (!(target instanceof EnderDragon) || !strata$ownsTarget(target)) {
            if (!(target instanceof ServerPlayer) && strata$ownsTarget(target)
                    && bot instanceof com.dwinovo.numen.api.entity.NumenPlayer body) {
                Vec3 point = StrikePoint.melee(body,target);
                if (point == null) return;
                body.look().at(point);
                if (!(body.mouse().pick() instanceof net.minecraft.world.phys.EntityHitResult hit) || hit.getEntity()!=target) return;
                body.mouse().attack();
            } else BotCommands.attackOnce(server, name);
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

    @Redirect(method = {"findAutoTarget", "scanForAuto"}, at = @At(value = "INVOKE", target = "Lvexbot/EffectiveSettings;targetPlayers()Z"))
    private boolean strata$players(EffectiveSettings settings) {
        return VexTargeting.choosingAlternate() || !VexTargeting.selectingForNumen() && settings.targetPlayers();
    }

    @Redirect(method = {"findAutoTarget", "scanForAuto"}, at = @At(value = "INVOKE", target = "Lvexbot/EffectiveSettings;targetBots()Z"))
    private boolean strata$bots(EffectiveSettings settings) {
        return VexTargeting.choosingAlternate() || !VexTargeting.selectingForNumen() && settings.targetBots();
    }

    // PlayerIndex is shared by the whole team. Only alternate shots need a private,
    // permission-filtered list. Let Vex rank it using its own fallback scan.
    @ModifyExpressionValue(method = "findAutoTarget", at = @At(value = "INVOKE",
            target = "Lvexbot/bot/ai/SwordPvpController;aiming()Z"))
    private boolean strata$useSharedPlayerIndex(boolean enabled) {
        return enabled && !VexTargeting.choosingAlternate();
    }

    @Redirect(method = "scanForAuto", at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/server/players/PlayerList;getPlayers()Ljava/util/List;"))
    private java.util.List<ServerPlayer> strata$eligiblePlayers(net.minecraft.server.players.PlayerList players) {
        var all = players.getPlayers();
        return VexTargeting.choosingAlternate() ? all.stream().filter(VexTargeting::permitsPlayer).toList() : all;
    }

    @ModifyArg(method = "findAutoTarget", index = 2, at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/server/level/ServerLevel;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"))
    private Predicate<Mob> strata$admitMob(Predicate<Mob> original) {
        return VexTargeting.selectingForNumen() ? original.and(VexTargeting::permitsMob) : original;
    }
}
