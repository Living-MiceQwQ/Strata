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
import com.dwinovo.numen.script.ScriptCatalog;
import com.dwinovo.numen.script.ScriptType;
import com.strata.tactics.VexOrder;
import com.strata.tactics.VexOrderTask.Outcome;
import com.strata.tactics.VexRetreatTask;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import vexbot.bot.ai.FollowFormation;
import vexbot.march.TeamMine;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Selects a job from the objective and its requested semantics before dispatch. */
final class VexTaskEntries {

    private static final Codec<?> INTEGER = LuaCodecs.of(Integer.class, "strata");
    private static final Codec<?> BOOLEAN = LuaCodecs.of(Boolean.class, "strata");
    private static final Codec<?> STRING = LuaCodecs.of(String.class, "strata");
    private static final Codec<?> POSITION = LuaCodecs.of(BlockPos.class, "strata");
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
                ApiFunction.builder("travel")
                        .summary("Go to a destination.")
                        .required("destination", VALUE, "Coordinates {x, y, z}, a block, an entity or its ID, or a group of cells.")
                        .positional("distance", INTEGER, "Arrival radius in blocks (0–64). Use 0 for an exact cell.",
                                "stop at the usual range for the destination")
                        .example("strata.vex.travel({x = 120, y = 64, z = -35})")
                        .kind(ScriptCatalog.Kind.JOB).returns(RESULT).server(VexTaskEntries::travel),
                ApiFunction.builder("follow")
                        .summary("Follow an entity or escort a player.")
                        .required("target", VALUE, "An Entity or its ID, or the string 'owner' to follow your owner.")
                        .positional("seconds", INTEGER, "How long to follow (1–1200 s).", "follow for 60 s")
                        .option("distance", INTEGER, "How close to stay while following on foot (2–16 blocks).", "stay within 3 blocks")
                        .option("elytra", BOOLEAN, "Use elytra to escort a player.", "follow on foot")
                        .option("formation", STRING, "Formation for a player escort, such as line or circle.", "no formation")
                        .example("strata.vex.follow('owner', 30)")
                        .example("strata.vex.follow(player, 30, {elytra = true})")
                        .kind(ScriptCatalog.Kind.JOB).returns(RESULT).server(VexTaskEntries::follow),
                ApiFunction.builder("retreat")
                        .summary("Move at least a specified distance from an entity, position or group of cells.")
                        .required("from", VALUE, "The entity, Pos, Block, Cluster or Cells to get away from.")
                        .required("distance", INTEGER, "How far away to get (1–64 blocks).")
                        .example("strata.vex.retreat(numen.scan.entities('hostile')[1], 10)")
                        .kind(ScriptCatalog.Kind.JOB).returns(RESULT).server(VexTaskEntries::retreat),
                ApiFunction.builder("mine")
                        .summary("Dig a cuboid or a selection of blocks.")
                        .required("blocks", VALUE, "One corner of a cuboid, or a Pos, Block, Cluster or list of cells to dig.")
                        .positional("to", POSITION, "Opposite inclusive corner of a cuboid.", "dig the given selection")
                        .option("count", INTEGER, "Limit how many blocks to dig.", "dig the whole selection")
                        .option("track_drops", BOOLEAN, "Return the drops from this dig.", "return counts only")
                        .note("Use strata.vex.harvest to dig and collect drops together.")
                        .example("strata.vex.mine({x = 3, y = 64, z = 4}, {x = 5, y = 66, z = 6})")
                        .example("strata.vex.mine(numen.scan.blocks('iron_ore')[1], {count = 4})")
                        .kind(ScriptCatalog.Kind.JOB).returns(RESULT).server(VexTaskEntries::mine));
    }

    private static Job<?> travel(ServerCall call, FnArgs args) {
        Object where = args.get("destination");
        Integer distance = args.<Integer>option("distance").orElse(null);
        if (distance != null) {
            checkRange(distance, 0, 64, "distance");
        }
        BlockPos pos = plainPosition(where);
        if (pos != null && !call.her().isPassenger() && !call.her().isFallFlying()
                && (distance == null || distance >= 2)) {
            return StrataVexApi.order(call, new VexOrder.Travel(StrataVexApi.checkedPosition(call, pos),
                    distance == null ? 0 : distance), 6_000);
        }
        Map<String, Object> nativeArgs = new HashMap<>(Map.of("where", where));
        if (distance != null && distance > 0) {
            nativeArgs.put("distance", (long) distance);
        }
        return NativeLuaEntries.run("numen.move.walk", call, nativeArgs);
    }

    private static Job<?> follow(ServerCall call, FnArgs args) {
        Object target = args.get("target");
        int seconds = Math.clamp(args.<Integer>option("seconds").orElse(60), 1, 1_200);
        int distance = Math.clamp(args.<Integer>option("distance").orElse(3), 2, 16);
        boolean elytra = args.<Boolean>option("elytra").orElse(false);
        FollowFormation.Type formation = followFormation(args.<String>option("formation").orElse("none"));
        boolean owner = "owner".equals(target);
        Entity leader = owner ? call.her().level().getServer().getPlayerList().getPlayer(call.her().getOwnerUuid())
                : call.entity(entityRef(target));
        boolean escort = elytra || formation != FollowFormation.Type.NONE;
        if (leader instanceof ServerPlayer player && player.level() == call.her().level()
                && !call.her().isPassenger() && (distance >= 3 || escort)) {
            int duration = seconds * 20;
            return StrataVexApi.order(call,
                    new VexOrder.Follow(player.getUUID(), elytra, formation, distance, duration, owner), duration + 20);
        }
        if (escort) {
            throw StrataVexApi.badArgument("An elytra or formation escort requires a reachable player");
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
        if (distance <= VexRetreatTask.LOCAL_RETREAT_RANGE && !call.her().isPassenger() && !call.her().isInWater()
                && (from instanceof Map<?, ?> table && table.containsKey("id")
                    || from instanceof String && Positions.coordinates(from) == null)
                && call.entity(entityRef(from)) instanceof LivingEntity threat) {
            return StrataVexApi.order(call, new VexOrder.Retreat(threat.getUUID(), threat.position(), distance), 2_400);
        }
        return NativeLuaEntries.run("numen.move.away", call, Map.of("from", from, "distance", (long) distance));
    }

    private static Job<?> mine(ServerCall call, FnArgs args) {
        Object blocks = args.get("blocks");
        BlockPos to = args.<BlockPos>option("to").orElse(null);
        Integer count = args.<Integer>option("count").orElse(null);
        boolean trackDrops = args.<Boolean>option("track_drops").orElse(false);
        Region region = to == null ? explicitRegion(blocks) : new Region(blockPos(blocks), to);
        if (region != null && !trackDrops && (count == null || count >= region.size())
                && (to != null || region.size() <= TeamMine.MAX_BLOCKS)) {
            return mineRegion(call, region);
        }
        if (to != null) {
            StrataVexApi.checkedPosition(call, region.from());
            StrataVexApi.checkedPosition(call, region.to());
            if (region.size() > LuaCodecs.MAX_CELLS) {
                throw StrataVexApi.badArgument("The selection exceeds " + LuaCodecs.MAX_CELLS + " cells");
            }
            blocks = BlockPos.betweenClosedStream(region.from(), region.to()).map(BlockPos::immutable)
                    .map(LuaCodecs::encode).toList();
        }
        Map<String, Object> nativeArgs = new HashMap<>(Map.of("blocks", blocks));
        if (count != null) {
            nativeArgs.put("count", (long) count);
        }
        return NativeLuaEntries.run("numen.work.dig", call, nativeArgs);
    }

    private static Job<Outcome> mineRegion(ServerCall call, Region region) {
        StrataVexApi.checkedPosition(call, region.from());
        StrataVexApi.checkedPosition(call, region.to());
        if (region.size() > TeamMine.MAX_BLOCKS) {
            throw StrataVexApi.badArgument("The region exceeds VexBot's " + TeamMine.MAX_BLOCKS + " block limit");
        }
        return StrataVexApi.order(call, new VexOrder.Mine(region.from(), region.to()), 12_000);
    }

    private static Region explicitRegion(Object raw) {
        BlockPos single = plainPosition(raw);
        if (single != null) {
            return new Region(single, single);
        }
        if (!(raw instanceof List<?> cells) || cells.isEmpty()) {
            return null;
        }
        var positions = new HashSet<BlockPos>();
        BlockPos min = null;
        BlockPos max = null;
        for (Object cell : cells) {
            BlockPos pos = plainPosition(cell);
            if (pos == null) {
                return null;
            }
            positions.add(pos);
            min = min == null ? pos : new BlockPos(Math.min(min.getX(), pos.getX()), Math.min(min.getY(), pos.getY()),
                    Math.min(min.getZ(), pos.getZ()));
            max = max == null ? pos : new BlockPos(Math.max(max.getX(), pos.getX()), Math.max(max.getY(), pos.getY()),
                    Math.max(max.getZ(), pos.getZ()));
        }
        Region region = new Region(min, max);
        return positions.size() == region.size() ? region : null;
    }

    private static BlockPos plainPosition(Object raw) {
        if (!(raw instanceof Map<?, ?> table) || table.containsKey("name") || table.containsKey("id")
                || table.containsKey("blocks") || table.containsKey("pos")
                || !(table.get("x") instanceof Number) || !(table.get("y") instanceof Number)
                || !(table.get("z") instanceof Number)) {
            return null;
        }
        return blockPos(raw);
    }

    private static BlockPos blockPos(Object raw) {
        try {
            return (BlockPos) POSITION.decode(raw);
        } catch (BadValue bad) {
            throw StrataVexApi.badArgument(bad.getMessage());
        }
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
            throw StrataVexApi.badArgument("unknown Vex formation " + name);
        }
    }

    private static void checkRange(int value, int min, int max, String name) {
        if (value < min || value > max) {
            throw StrataVexApi.badArgument(name + " must be between " + min + " and " + max);
        }
    }

    private record Region(BlockPos from, BlockPos to) {
        private Region {
            BlockPos first = from;
            from = new BlockPos(Math.min(first.getX(), to.getX()), Math.min(first.getY(), to.getY()),
                    Math.min(first.getZ(), to.getZ()));
            to = new BlockPos(Math.max(first.getX(), to.getX()), Math.max(first.getY(), to.getY()),
                    Math.max(first.getZ(), to.getZ()));
        }

        long size() {
            long width = (long) to.getX() - from.getX() + 1;
            long height = (long) to.getY() - from.getY() + 1;
            long depth = (long) to.getZ() - from.getZ() + 1;
            // Cap before multiplying coordinates, which may span the signed integer range.
            long limit = Math.max(TeamMine.MAX_BLOCKS, LuaCodecs.MAX_CELLS);
            return width > limit || height > limit || depth > limit ? Long.MAX_VALUE : width * height * depth;
        }
    }
}
