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
