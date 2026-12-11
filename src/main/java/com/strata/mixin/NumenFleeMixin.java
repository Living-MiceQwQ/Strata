package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.combat.Haven;
import com.dwinovo.numen.combat.Menace;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.strata.tactics.AutomaticThreats;
import com.strata.tactics.CombatEngagement;
import com.strata.tactics.RetreatTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.EnderMan;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.stream.Stream;

@Mixin(targets = "com.dwinovo.numen.task.chain.FleeChain", remap = false)
abstract class NumenFleeMixin {
    @Shadow private boolean fleeing;
    @Unique private boolean strata$preciseHaven;
    @Unique private List<Mob> strata$pursuedBy = List.of();

    @Inject(method = "chasers", at = @At("HEAD"), cancellable = true)
    private static void strata$chasingThreats(NumenPlayer body, CallbackInfoReturnable<List<Mob>> callback) {
        callback.setReturnValue(AutomaticThreats.pursuers(body));
    }

    @Inject(method = "mustBreakOff", at = @At("RETURN"), cancellable = true)
    private static void strata$retreatFromUnanswerableThreats(NumenPlayer body, CallbackInfoReturnable<Boolean> callback) {
        List<Mob> threats = AutomaticThreats.pursuers(body);
        if (threats.stream().anyMatch(mob -> AutomaticThreats.forcesRetreat(body, mob))
                || strata$preferShelter(body, threats) != null) {
            callback.setReturnValue(true);
        } else if (!threats.isEmpty() && threats.stream().allMatch(mob -> strata$distantEnderman(body, mob))) {
            // Track a distant Enderman without abandoning work or picking a random direction.
            callback.setReturnValue(false);
        } else if (!threats.isEmpty() && !Menace.outmatched(body)
                && threats.stream().allMatch(mob -> AutomaticThreats.hasRangedAttack(mob) || strata$distantEnderman(body, mob))) {
            callback.setReturnValue(false);
        }
    }

    @ModifyExpressionValue(method = "canRun", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/task/chain/FleeChain;mustBreakOff(Lcom/dwinovo/numen/api/entity/NumenPlayer;)Z"))
    private boolean strata$finishAlertRetreat(boolean beaten, NumenPlayer body) {
        if (!fleeing) {
            return beaten;
        }
        boolean lowHealth = Menace.outmatched(body);
        return beaten || strata$pursuedBy.stream().anyMatch(mob -> strata$stillPursuing(body, mob)
                && (lowHealth || AutomaticThreats.unansweredRangedThreat(body, mob)));
    }

    @ModifyExpressionValue(method = "canRun", at = @At(value = "INVOKE", remap = true,
            target = "Lcom/dwinovo/numen/combat/Menace;hostilesAround(Lnet/minecraft/world/entity/Entity;D)Ljava/util/List;"))
    private List<Mob> strata$keepActivePursuers(List<Mob> threats, NumenPlayer body) {
        return strata$retreatThreats(body);
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void strata$rememberPursuers(NumenPlayer body, CallbackInfoReturnable<TaskState> callback) {
        if (!fleeing) {
            strata$pursuedBy = AutomaticThreats.pursuers(body);
        }
    }

    @Redirect(method = "tick", at = @At(value = "INVOKE", remap = true,
            target = "Lcom/dwinovo/numen/combat/Haven;awayFrom(Lnet/minecraft/world/entity/LivingEntity;Ljava/util/List;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos strata$findRetreatGoal(LivingEntity entity, List<Mob> nearby) {
        NumenPlayer body = (NumenPlayer) entity;
        List<Mob> threats = strata$retreatThreats(body);
        if (body.isInWater()) {
            BlockPos waterGoal = RetreatTerrain.waterExit(body, threats);
            if (waterGoal != null) {
                strata$preciseHaven = true;
                return waterGoal;
            }
        }
        BlockPos shelter = strata$preferShelter(body, threats);
        strata$preciseHaven = shelter != null;
        return shelter != null ? shelter : Haven.awayFrom(body, nearby);
    }

    @ModifyConstant(method = "tick", constant = @Constant(doubleValue = 2.0))
    private double strata$reachTheWaterExit(double normalTolerance) {
        return strata$preciseHaven ? 0.5 : normalTolerance;
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void strata$healWhileFleeing(NumenPlayer body, CallbackInfoReturnable<TaskState> callback) {
        List<Mob> threats = strata$retreatThreats(body);
        CombatEngagement.of(body).healDuringRetreat(threats.isEmpty() ? null : threats.getFirst());
    }

    @Unique
    private List<Mob> strata$retreatThreats(NumenPlayer body) {
        return Stream.concat(AutomaticThreats.pursuers(body).stream(),
                strata$pursuedBy.stream().filter(mob -> strata$stillPursuing(body, mob))).distinct().toList();
    }

    @Unique
    private static boolean strata$stillPursuing(NumenPlayer body, Mob mob) {
        return !(mob instanceof EnderMan) && mob.isAlive() && mob.level() == body.level()
                && mob.distanceToSqr(body) <= Menace.FLEE_DISTANCE * Menace.FLEE_DISTANCE
                && AutomaticThreats.targetOf(mob) == body && AutomaticThreats.canEngage(body, mob);
    }

    @Unique
    private static BlockPos strata$preferShelter(NumenPlayer body, List<Mob> threats) {
        return !threats.isEmpty() && threats.stream().allMatch(mob -> strata$distantEnderman(body, mob))
                ? RetreatTerrain.endermanShelter(body) : null;
    }

    @Unique
    private static boolean strata$distantEnderman(NumenPlayer body, Mob mob) {
        return mob instanceof EnderMan && !AutomaticThreats.withinMeleeThreat(body, mob);
    }

    @ModifyArg(method = "done", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/task/reflex/NumenReflexes;report(Lcom/dwinovo/numen/api/entity/NumenPlayer;Lcom/dwinovo/numen/api/task/reflex/Reflex;Ljava/lang/String;Ljava/util/List;)V"),
            index = 2)
    private String strata$describeRetreatEnd(String message) {
        return message.startsWith("broke off and ran") ? "I pulled out of range of the mobs targeting me." : message;
    }
}
