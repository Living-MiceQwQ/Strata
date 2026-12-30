package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenCommands;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.agent.AgentAccess;
import net.minecraft.commands.CommandSourceStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Predicate;

@Mixin(value = NumenCommands.class, remap = false)
abstract class NumenCommandsMixin {
    @Shadow @Final @Mutable private static Predicate<CommandSourceStack> FOR_PLAYERS;

    @Inject(method = "<clinit>", at = @At("TAIL"))
    private static void strata$admitAdmins(CallbackInfo ci) {
        FOR_PLAYERS = FOR_PLAYERS.or(source ->
                source.getEntity() instanceof NumenPlayer bot && AgentAccess.enabled(bot));
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method = "listRules",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;getUUID()Ljava/util/UUID;", remap = true))
    private static java.util.UUID strata$ownerRulesStore(net.minecraft.server.level.ServerPlayer player) {
        if (player instanceof NumenPlayer bot && bot.getOwnerUuid() != null) {
            return bot.getOwnerUuid();
        }
        return player.getUUID();
    }
}
