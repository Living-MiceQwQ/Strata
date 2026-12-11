package com.strata.api;

import com.dwinovo.numen.api.sdk.ApiFunction;
import com.dwinovo.numen.api.sdk.BadValue;
import com.dwinovo.numen.api.sdk.Codec;
import com.dwinovo.numen.api.sdk.EntityRef;
import com.dwinovo.numen.api.sdk.FnArgs;
import com.dwinovo.numen.api.sdk.Job;
import com.dwinovo.numen.api.sdk.LuaCodecs;
import com.dwinovo.numen.api.sdk.Positions;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import com.dwinovo.numen.script.ScriptCatalog;
import com.dwinovo.numen.script.ScriptType;
import com.strata.tactics.TacticalSettings;
import com.strata.tactics.VexOrder;
import com.strata.tactics.VexOrderTask.Outcome;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import vexbot.bot.ai.FollowFormation;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Selects a job from the objective and its requested semantics before dispatch. */
final class VexTaskEntries {

    private static final double LOCAL_RETREAT_RANGE = 12.0;
    private static final Codec<?> INTEGER = LuaCodecs.of(Integer.class, "strata");
    private static final Codec<?> BOOLEAN = LuaCodecs.of(Boolean.class, "strata");
    private static final Codec<?> STRING = LuaCodecs.of(String.class, "strata");
    private static final Codec<?> ENTITY = LuaCodecs.of(EntityRef.class, "strata");
    private static final Codec<Object> VALUE = new Codec<>() {
        @Override public ScriptType type() { return new ScriptType.Simple("any"); }
        @Override public Object decode(Object value) { return value; }
        @Override public Object encode(Object value) { return value; }
    };
    private static final Codec<Object> RESULT = new Codec<>() {
        @Override public ScriptType type() { return new ScriptType.Simple("table"); }
        @Override public Object decode(Object value) { return value; }

        @Override
        public Object encode(Object value) {
            if (value instanceof Outcome result) {
                return Map.of("x", result.x(), "y", result.y(), "z", result.z(),
                        "pos", Map.of("x", result.x(), "y", result.y(), "z", result.z()),
                        "ticks", result.ticks(), "mined", result.mined(), "dug", result.mined());
            }
            return LuaCodecs.encode(value);
        }
    };

    private VexTaskEntries() {}

    static List<ApiFunction> functions() {
        return List.of(
                ApiFunction.builder("follow")
                        .summary("Follow an entity or escort a player.")
                        .required("target", VALUE, "An entity, its ID, or 'owner'.")
                        .positional("seconds", INTEGER, "How long to follow (1–1200 s).", "follow for 60 s")
                        .option("distance", INTEGER, "How close to stay while following on foot (2–16 blocks).", "stay within 3 blocks")
                        .option("elytra", BOOLEAN, "Use elytra to escort a player.", "follow on foot")
                        .option("formation", STRING, "Formation for a player escort, such as line or circle.", "no formation")
                        .example("strata.vex.follow('owner', 30)")
                        .example("strata.vex.follow(player, 30, {elytra = true})")
                        .kind(ScriptCatalog.Kind.JOB).returns(RESULT).server(VexTaskEntries::follow),
                ApiFunction.builder("retreat")
                        .summary("Move at least a specified distance from an entity, position or group of cells.")
                        .required("from", VALUE, "An entity (its starting position), Pos, Block, Cluster or Cells.")
                        .required("distance", INTEGER, "How far away to get (1–64 blocks).")
                        .example("strata.vex.retreat(numen.scan.entities('hostile')[1], 10)")
                        .kind(ScriptCatalog.Kind.JOB).returns(RESULT).server(VexTaskEntries::retreat));
    }

    private static Job<?> follow(ServerCall call, FnArgs args) {
        Object target = args.get("target");
        int seconds = Math.clamp(args.<Integer>option("seconds").orElse(60), 1, 1_200);
        int distance = Math.clamp(args.<Integer>option("distance").orElse(3), 2, 16);
        boolean elytra = args.<Boolean>option("elytra").orElse(false);
        FollowFormation.Type formation = followFormation(args.<String>option("formation").orElse("none"));
        boolean owner = "owner".equals(target);
        if (elytra || formation != FollowFormation.Type.NONE) {
            var leader = owner ? call.her().level().getServer().getPlayerList().getPlayer(call.her().getOwnerUuid())
                    : call.entity(entityRef(target));
            if (!(leader instanceof ServerPlayer player) || player.level() != call.her().level() || !player.isAlive()) {
                throw new ApiError(ErrorKind.NOT_FOUND, "A formation or elytra escort requires a player in this dimension", null);
            }
            if (call.her().isPassenger()) {
                throw StrataVexApi.badArgument("Dismount before starting a formation or elytra escort");
            }
            int duration = seconds * 20;
            return StrataVexApi.order(call,
                    new VexOrder.Follow(player.getUUID(), elytra, formation, distance, duration, owner), duration + 20);
        }
        Map<String, Object> nativeArgs = new HashMap<>(Map.of("distance", (long) distance, "seconds", (long) seconds));
        if (!owner) {
            nativeArgs.put("entity", target);
        }
        return NativeLuaEntries.run("numen.move.follow", call, nativeArgs);
    }

    private static Job<?> retreat(ServerCall call, FnArgs args) {
        Object from = args.get("from");
        int distance = args.get("distance");
        checkRange(distance, 1, 64, "distance");
        double localRange = LOCAL_RETREAT_RANGE;
        if (TacticalSettings.enabled() && distance <= localRange && !call.her().isPassenger()
                && !call.her().isInWater() && !call.her().isFallFlying()
                && (from instanceof Map<?, ?> table && table.containsKey("id") && !table.containsKey("x")
                    || from instanceof String && Positions.coordinates(from) == null)
                && call.entity(entityRef(from)) instanceof LivingEntity threat && threat.isAlive()
                && call.her().distanceToSqr(threat) <= localRange * localRange) {
            return StrataVexApi.order(call, new VexOrder.Retreat(threat.getUUID(), threat.position(), distance), 2_400);
        }
        return NativeLuaEntries.run("numen.move.away", call, Map.of("from", from, "distance", (long) distance));
    }

    private static EntityRef entityRef(Object raw) {
        try {
            return (EntityRef) ENTITY.decode(raw);
        } catch (BadValue bad) {
            throw StrataVexApi.badArgument(bad.getMessage());
        }
    }

    private static FollowFormation.Type followFormation(String name) {
        try {
            return FollowFormation.Type.valueOf(name.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw StrataVexApi.badArgument("unknown formation " + name);
        }
    }

    private static void checkRange(int value, int min, int max, String name) {
        if (value < min || value > max) {
            throw StrataVexApi.badArgument(name + " must be between " + min + " and " + max);
        }
    }
}
