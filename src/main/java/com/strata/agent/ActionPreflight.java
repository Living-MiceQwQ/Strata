package com.strata.agent;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.dwinovo.numen.build.BuildStates;
import com.dwinovo.numen.permission.Verdict;
import com.dwinovo.numen.script.ApiReply;
import com.dwinovo.numen.script.ErrorKind;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Unified upfront permission preflight for explicit build/dig actions.
 * Rejects guaranteed DENY verdicts before pathfinding or walking begins.
 * ASK verdicts are NOT rejected here — they flow into the normal consent path.
 * Dynamic runtime re-checks remain active in Gate/Work as the safety net for world changes.
 */
public final class ActionPreflight {
    private static final int MAX_PRECHECK_CELLS = 512;

    private ActionPreflight() {}

    /**
     * Returns an ApiReply error JSON string if the explicit action is guaranteed DENIED,
     * or null if it should proceed normally.
     */
    public static String check(String function, JsonObject args, NumenPlayer body) {
        if (body == null || args == null || function == null) return null;
        return switch (function) {
            case "numen.build.place" -> checkBuildPlace(args, body);
            case "numen.work.dig", "strata.work.dig" -> checkDig(args, body);
            default -> null;
        };
    }

    private static String checkBuildPlace(JsonObject args, NumenPlayer body) {
        if (!args.has("design") || !args.get("design").isJsonArray()) return null;
        var cells = args.getAsJsonArray("design");
        if (cells.isEmpty() || cells.size() > MAX_PRECHECK_CELLS) return null;

        ServerLevel level = body.level();
        var gate = Permission.gateFor(body);
        for (JsonElement elem : cells) {
            if (!elem.isJsonObject()) continue;
            JsonObject cell = elem.getAsJsonObject();
            BlockPos pos = readPos(cell);
            if (pos == null || !level.isInWorldBounds(pos) || !level.hasChunkAt(pos)) continue;

            BlockState current = level.getBlockState(pos);
            String blockName = cell.has("name") && cell.get("name").isJsonPrimitive()
                    ? cell.get("name").getAsString()
                    : (cell.has("block") && cell.get("block").isJsonPrimitive() ? cell.get("block").getAsString() : null);
            if (blockName == null || blockName.isBlank()) continue;

            BlockState wanted;
            try {
                wanted = BuildStates.parse(blockName, false).blockState();
            } catch (IllegalArgumentException ignored) {
                continue;
            }
            if (current == wanted) continue;

            if (!current.isAir()) {
                Verdict breakVerdict = gate.judgeLive(Action.breakBlock(pos, current), level);
                if (breakVerdict.kind() == Verdict.Kind.DENY) {
                    return ApiReply.error(ErrorKind.DENIED,
                            "Permission denied at " + pos.toShortString() + " (break): " + breakVerdict.reason(),
                            "Adjust the design or ask the owner to update permissions.", null).toString();
                }
            }
            if (!wanted.isAir()) {
                Verdict placeVerdict = gate.judgeLive(Action.place(pos, current, wanted.getBlock().asItem()), level);
                if (placeVerdict.kind() == Verdict.Kind.DENY) {
                    return ApiReply.error(ErrorKind.DENIED,
                            "Permission denied at " + pos.toShortString() + " (place): " + placeVerdict.reason(),
                            "Adjust the design or ask the owner to update permissions.", null).toString();
                }
            }
        }
        return null;
    }

    private static String checkDig(JsonObject args, NumenPlayer body) {
        if (!args.has("blocks") || !args.get("blocks").isJsonArray()) return null;
        var targets = args.getAsJsonArray("blocks");
        if (targets.isEmpty() || targets.size() > MAX_PRECHECK_CELLS) return null;

        ServerLevel level = body.level();
        var gate = Permission.gateFor(body);
        int checked = 0;
        int denied = 0;
        String firstReason = null;
        BlockPos firstPos = null;

        for (JsonElement elem : targets) {
            if (!elem.isJsonObject()) continue;
            BlockPos pos = readPos(elem.getAsJsonObject());
            if (pos == null || !level.isInWorldBounds(pos) || !level.hasChunkAt(pos)) continue;
            BlockState current = level.getBlockState(pos);
            if (current.isAir()) continue;
            checked++;
            Verdict verdict = gate.judgeLive(Action.breakBlock(pos, current), level);
            if (verdict.kind() == Verdict.Kind.DENY) {
                denied++;
                if (firstReason == null) {
                    firstReason = verdict.reason();
                    firstPos = pos;
                }
            } else {
                // At least one target is allowed or askable; let the task proceed normally.
                return null;
            }
        }
        if (checked > 0 && denied == checked) {
            return ApiReply.error(ErrorKind.DENIED,
                    "Permission denied at " + firstPos.toShortString() + " (break): " + firstReason,
                    "Choose permitted blocks or ask the owner to update permissions.", null).toString();
        }
        return null;
    }

    private static BlockPos readPos(JsonObject obj) {
        JsonObject p = obj.has("pos") && obj.get("pos").isJsonObject() ? obj.getAsJsonObject("pos") : obj;
        if (!p.has("x") || !p.has("y") || !p.has("z")) return null;
        if (!p.get("x").isJsonPrimitive() || !p.get("y").isJsonPrimitive() || !p.get("z").isJsonPrimitive()) return null;
        try {
            return new BlockPos(
                    (int) Math.floor(p.get("x").getAsDouble()),
                    (int) Math.floor(p.get("y").getAsDouble()),
                    (int) Math.floor(p.get("z").getAsDouble()));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
