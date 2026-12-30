package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;
import com.strata.agent.ModelContext;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = NumenEvents.class, remap = false)
abstract class NumenModelEventsMixin {
    @org.spongepowered.asm.mixin.injection.ModifyVariable(method="taskFinished", at=@At("HEAD"), argsOnly=true, ordinal=1)
    private static String strata$publicName(String name) {
        return com.strata.api.WorkLuaEntries.helpName(name);
    }

    @org.spongepowered.asm.mixin.injection.ModifyVariable(method="taskFinished", at=@At("HEAD"), argsOnly=true, ordinal=0)
    private static com.dwinovo.numen.api.task.TaskResult strata$stopAttribution(
            com.dwinovo.numen.api.task.TaskResult result,
            @com.llamalad7.mixinextras.sugar.Local(argsOnly=true) NumenPlayer body) {
        if (result == null || body == null || result.message() == null) return result;
        String rewritten = com.strata.agent.StopAttribution.rewrite(body.getUUID(), result.message());
        if (rewritten.equals(result.message())) return result;
        return new com.dwinovo.numen.api.task.TaskResult(result.success(), rewritten, result.value(), result.kind(), result.hint());
    }

    @Inject(method = "gone", at = @At("HEAD"), cancellable = true)
    private static void strata$dedupReportedKill(NumenPlayer body, net.minecraft.world.entity.Entity mob,
                                               net.minecraft.world.entity.LivingEntity killer, CallbackInfo callback) {
        if (mob != null && com.strata.tactics.VexOrderTask.consumeReportedKill(body, mob.getUUID())) {
            callback.cancel();
        }
    }

    @ModifyArg(method="inventoryFull",at=@At(value="INVOKE",
            target="Lcom/dwinovo/numen/api/event/NumenEvents;emit(Lcom/dwinovo/numen/api/entity/NumenPlayer;Ljava/lang/String;Ljava/util/Map;Ljava/lang/String;Z)V"),index=4)
    private static boolean strata$fullPack(boolean urgent) { return false; }

    @ModifyArg(method="inventoryFull",at=@At(value="INVOKE",
            target="Lcom/dwinovo/numen/api/event/NumenEvents;emit(Lcom/dwinovo/numen/api/entity/NumenPlayer;Ljava/lang/String;Ljava/util/Map;Ljava/lang/String;Z)V"),index=3)
    private static String strata$fullPackAdvice(String message) {
        return message.split(", and anything else",2)[0]+". Free space with numen.inv.store when safe.";
    }

    @Inject(method = "gotHungry", at = @At("HEAD"), cancellable = true)
    private static void strata$foodIsLocal(NumenPlayer body, int foodLevel, CallbackInfo callback) {
        callback.cancel();
    }

    @Inject(method = "targeted", at = @At("HEAD"), cancellable = true)
    private static void strata$targetingIsLocal(NumenPlayer body, Mob mob, CallbackInfo callback) {
        callback.cancel();
    }

    @ModifyArg(method = "companionHurt", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/api/event/NumenEvents;emit(Lcom/dwinovo/numen/api/entity/NumenPlayer;Ljava/lang/String;Ljava/util/Map;Ljava/lang/String;Z)V"),
            index = 3)
    private static String strata$keepHealthFact(String message) {
        return message.replace(ModelContext.HURT_DIRECTIVE, "");
    }

    @ModifyArg(method = "companionHurt", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/api/event/NumenEvents;emit(Lcom/dwinovo/numen/api/entity/NumenPlayer;Ljava/lang/String;Ljava/util/Map;Ljava/lang/String;Z)V"),
            index = 4)
    private static boolean strata$hurtIsAmbient(boolean urgent) {
        return false;
    }
}
