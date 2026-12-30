package com.strata.agent;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.platform.Services;
import com.strata.tactics.PlayerCombat;
import com.strata.tactics.PlayerCombat.Tier;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

/** Neither the owner nor the caller's privileges come from the wire. */
public final class AgentSettings {
    private AgentSettings() {}

    public enum Change { READ, TIER, ADMIN_ON, ADMIN_OFF }

    public record Request(UUID body, Change change, Tier tier) implements CustomPacketPayload {
        public static final Type<Request> ID = new Type<>(Identifier.fromNamespaceAndPath("strata", "settings_v2"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.ofMember(
                Request::write, b -> new Request(b.readUUID(), b.readEnum(Change.class), b.readEnum(Tier.class)));

        private void write(RegistryFriendlyByteBuf b) {
            b.writeUUID(body);
            b.writeEnum(change);
            b.writeEnum(tier);
        }

        @Override public Type<Request> type() { return ID; }
    }

    public record State(UUID body, boolean present, Tier tier, Tier ceiling, boolean admin, boolean mayGrant)
            implements CustomPacketPayload {
        public static final Type<State> ID = new Type<>(Identifier.fromNamespaceAndPath("strata", "settings_state_v2"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.ofMember(
                State::write, b -> new State(b.readUUID(), b.readBoolean(), b.readEnum(Tier.class),
                        b.readEnum(Tier.class), b.readBoolean(), b.readBoolean()));

        private void write(RegistryFriendlyByteBuf b) {
            b.writeUUID(body);
            b.writeBoolean(present);
            b.writeEnum(tier);
            b.writeEnum(ceiling);
            b.writeBoolean(admin);
            b.writeBoolean(mayGrant);
        }

        @Override public Type<State> type() { return ID; }
    }

    public static void register() {
        PayloadTypeRegistry.playC2S().register(Request.ID, Request.CODEC);
        PayloadTypeRegistry.playS2C().register(State.ID, State.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Request.ID, (request, ctx) -> {
            ServerPlayer owner = ctx.player();
            if (owner instanceof NumenPlayer) return;
            ctx.responseSender().sendPacket(apply(owner, request));
        });
    }

    private static State apply(ServerPlayer owner, Request request) {
        var target = owner.level().getServer().getPlayerList().getPlayer(request.body());
        if (!(target instanceof NumenPlayer bot) || !bot.isOwnedByPlayer(owner.getUUID()))
            return new State(request.body(), false, Tier.NO_PLAYERS, Tier.NO_PLAYERS, false, false);

        boolean mayGrant = Services.permissions().isAdmin(owner.createCommandSourceStack());
        switch (request.change()) {
            case READ -> {}
            case TIER -> PlayerCombat.setTier(bot.getUUID(), request.tier());
            case ADMIN_ON, ADMIN_OFF -> {
                boolean enabled = request.change() == Change.ADMIN_ON;
                if (mayGrant && enabled != AgentAccess.enabled(bot)) {
                    AgentAccess.setAdmin(bot, enabled);
                    owner.createCommandSourceStack().sendSuccess(() -> Component.literal(
                            "Strata admin " + bot.getScoreboardName() + (enabled ? " ON (OP 4)" : " OFF")), true);
                }
            }
        }
        return new State(bot.getUUID(), true, PlayerCombat.tier(bot.getUUID()), PlayerCombat.ceiling(bot.getUUID()),
                AgentAccess.enabled(bot), mayGrant);
    }
}
