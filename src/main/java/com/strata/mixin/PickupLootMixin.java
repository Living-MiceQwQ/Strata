package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.strata.pickup.PickupSources;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(LivingEntity.class)
abstract class PickupLootMixin {
    @org.spongepowered.asm.mixin.injection.Inject(method = "applyItemBlocking",
            at = @org.spongepowered.asm.mixin.injection.At("RETURN"))
    private void strata$blockedHit(ServerLevel level, DamageSource cause, float amount,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Float> result) {
        if ((Object)this instanceof NumenPlayer b && result.getReturnValue() > 0 && cause.getEntity() != null) {
            com.strata.navigation.ReturnRisk.of(b).contact(b,cause.getEntity());
            com.strata.StrataMod.LOG.info("[strata-block] body={} tick={} attacker={} blocked={} hp={} direct={} incoming={}", b.getUUID(), level.getGameTime(),
                    cause.getEntity().getUUID(),result.getReturnValue(),b.getHealth(),
                    cause.getDirectEntity() == null ? "-" : cause.getDirectEntity().getUUID(),amount);
        }
    }

    @WrapMethod(method = "hurtServer")
    private boolean strata$projectileLoss(ServerLevel level, DamageSource cause, float amount, Operation<Boolean> original) {
        if (cause.getEntity() instanceof NumenPlayer attacker && (Object)this instanceof net.minecraft.server.level.ServerPlayer victim
                && victim != attacker && (com.strata.tactics.PlayerCombat.denial(attacker.getUUID(), attacker.getOwnerUuid(), victim) != null
                || !com.dwinovo.numen.api.permission.Permission.judge(attacker,
                    com.dwinovo.numen.api.permission.Action.attack(victim)).allowed())) return false;
        if (!((Object)this instanceof NumenPlayer b) || !cause.is(net.minecraft.tags.DamageTypeTags.IS_PROJECTILE))
            return original.call(level,cause,amount);
        float before = b.getHealth() + b.getAbsorptionAmount();
        boolean result = original.call(level,cause,amount);
        com.strata.StrataMod.LOG.info("[strata-impact] body={} tick={} direct={} before={} after={} accepted={}",
                b.getUUID(),level.getGameTime(),cause.getDirectEntity() == null ? "-" : cause.getDirectEntity().getUUID(),
                before,b.getHealth()+b.getAbsorptionAmount(),result);
        return result;
    }

    @WrapMethod(method = "dropAllDeathLoot")
    private void strata$markLoot(ServerLevel level, DamageSource cause, Operation<Void> original) {
        LivingEntity victim = (LivingEntity) (Object) this;
        var owner = cause.getEntity() == null ? victim.getKillCredit() : cause.getEntity();
        if (owner instanceof NumenPlayer || PickupSources.killer() != null) {
            NumenPlayer body = owner instanceof NumenPlayer b ? b : null;
            if (body != null) com.strata.tactics.EndermanWatch.of(body).killed(body,victim);
            var task = body == null ? null :
                    com.dwinovo.numen.api.task.CompanionTickDispatcher.currentTaskFor(body.getUUID());
            boolean requested = body != null && !com.strata.body.BodySchedule.of(body).combat()
                    && (com.strata.tactics.VexOrderTask.attacking(body, victim.getUUID())
                    || task instanceof com.dwinovo.numen.task.interact.InteractEntityTaskRecord use
                        && use.button == com.dwinovo.numen.task.MouseButton.LEFT
                        && use.entity.equals(com.dwinovo.numen.api.sdk.EntityRef.of(victim))
                    || task instanceof com.dwinovo.numen.task.combat.AttackTaskRecord attack
                        && !"mob_defense".equals(attack.getToolName()) && attack.entityIds.contains(victim.getId()));
            PickupSources.loot(body, requested, () -> original.call(level, cause));
        } else {
            original.call(level, cause);
        }
    }
}
