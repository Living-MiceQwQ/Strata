package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskRecord;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.strata.tactics.AutomaticThreats;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(targets = "com.dwinovo.numen.task.combat.AttackCompanionTask", remap = false)
abstract class NumenAutomaticAttackMixin {
    @Unique private NumenPlayer strata$defendingBody;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void strata$identifyDefense(NumenPlayer body, @Coerce Object record, CallbackInfo callback) {
        if (record instanceof TaskRecord<?> task && task.getToolName().equals("mob_defense")) {
            strata$defendingBody = body;
        }
    }

    @ModifyExpressionValue(method = "surveyField", at = @At(value = "INVOKE", remap = true,
            target = "Lcom/dwinovo/numen/combat/Menace;hostilesAround(Lnet/minecraft/world/entity/Entity;D)Ljava/util/List;"))
    private List<Mob> strata$ignoreObstructedThreats(List<Mob> threats) {
        return strata$defendingBody == null ? threats : AutomaticThreats.reachable(strata$defendingBody, threats);
    }

    @Redirect(method = "surveyField", at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/entity/Mob;getTarget()Lnet/minecraft/world/entity/LivingEntity;"))
    private LivingEntity strata$currentDefenseTarget(Mob mob) {
        return strata$defendingBody == null ? mob.getTarget() : AutomaticThreats.targetOf(mob);
    }
}
