package com.strata.mixin;

import com.dwinovo.numen.api.brain.ServerBrains;
import com.dwinovo.numen.api.home.Homes;
import com.dwinovo.numen.api.library.Library;
import com.llamalad7.mixinextras.sugar.Local;
import com.strata.agent.WorldModules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.UUID;
import java.util.function.Function;

@Mixin(value = ServerBrains.class, remap = false)
abstract class WorldModulesMixin {
    @ModifyArg(method = "start", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/api/script/Modules;init(Ljava/util/function/Function;)V"), index = 0)
    private static Function<UUID, Library> strata$scope(Function<UUID, Library> source, @Local Homes homes) {
        return WorldModules.scope(homes, source);
    }
    @Inject(method = "reload", at = @At("RETURN"))
    private static void strata$reload(CallbackInfo ci) { WorldModules.reload(); }
}
