package com.strata.navigation;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.pathing.spec.*;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.*;
import java.util.*;

/** Optional inclusive feet-height band. Scope ends as soon as the walk runner is constructed. */
public record WalkLimits(int min,int max) {
    private static final ThreadLocal<WalkLimits> pending=new ThreadLocal<>();
    public record BandExit(int currentY, int minY, int maxY) {
        public Map<String, Object> toMap() {
            return Map.of(
                    "reason", "left_y_range",
                    "current_y", currentY,
                    "min_y", minY,
                    "max_y", maxY);
        }
    }
    private static final Map<UUID, BandExit> exits = new java.util.concurrent.ConcurrentHashMap<>();
    public static void recordExit(UUID bodyId, int currentY, int minY, int maxY) {
        if (bodyId != null) exits.put(bodyId, new BandExit(currentY, minY, maxY));
    }
    public static BandExit consumeExit(UUID bodyId) {
        return bodyId == null ? null : exits.remove(bodyId);
    }
    public boolean contains(int y) { return min<=y && y<=max; }
    public static WalkLimits current() { return pending.get(); }
    public static void apply(WalkLimits range,Runnable action) {
        var previous=pending.get();
        pending.set(range);
        try { action.run(); } finally { if (previous==null) pending.remove(); else pending.set(previous); }
    }
    public static WalkLimits read(Object raw) {
        if (!(raw instanceof Map<?,?> opts) || opts.size()!=1 || !(opts.get("y_range") instanceof Map<?,?> y)
                || y.size()!=2 || !(y.get("min") instanceof Number low) || !(y.get("max") instanceof Number high)
                || low.doubleValue()!=low.intValue() || high.doubleValue()!=high.intValue() || low.intValue()>high.intValue())
            throw new ApiError(ErrorKind.BAD_ARGUMENT,"Use strata.move.travel(pos,2,{y_range={min=60,max=80}})",null);
        return new WalkLimits(low.intValue(),high.intValue());
    }
    public JsonObject encode() {
        var json=new JsonObject();
        json.addProperty("min",min);
        json.addProperty("max",max);
        return json;
    }
    /** Auto-stage pure height walks (e.g. {@code strata.move.travel({y=-54})}) in ~22-block steps. */
    public static Integer nextHeightStage(int currentY, int targetY, WalkLimits band) {
        int delta = targetY - currentY;
        if (Math.abs(delta) <= 24) return null;
        int stepY = currentY + Integer.signum(delta) * 22;
        if (delta < 0) stepY = Math.max(stepY, targetY);
        else stepY = Math.min(stepY, targetY);
        if (band != null) stepY = Math.clamp(stepY, band.min(), band.max());
        if (stepY == currentY || stepY == targetY) return null;
        return stepY;
    }

    /** Prefer dry landings in loaded terrain on large elevation changes. Never build a waypoint. */
    public static BlockPos landing(NumenPlayer body,BlockPos target,WalkLimits band) {
        var start=body.blockPosition();
        int delta=target.getY()-start.getY();
        if (Math.abs(delta)<32 || body.isInWater() || body.isPassenger()) return null;
        int rise=Integer.signum(delta)*16;
        double t=(double)rise/delta;
        var mid=start.offset((int)Math.round(t*(target.getX()-start.getX())),rise,
                (int)Math.round(t*(target.getZ()-start.getZ())));
        if (mid.distSqr(start)>48*48) return null;
        var level=body.level();
        for (var p:BlockPos.withinManhattan(mid,4,3,4)) {
            if (band!=null && !band.contains(p.getY()) || !level.hasChunkAt(p)) continue;
            var floor=level.getBlockState(p.below());
            if (!floor.isFaceSturdy(level,p.below(),net.minecraft.core.Direction.UP)
                    || floor.is(Blocks.MAGMA_BLOCK) || !level.getBlockState(p).isAir() || !level.getBlockState(p.above()).isAir()) continue;
            if (p.distSqr(target)<start.distSqr(target)) return p.immutable();
        }
        return null;
    }

    public static RouteSpec restrict(RouteSpec base,NumenPlayer body,WalkLimits range) {
        var breaking=new HashSet<Block>(List.of(Blocks.CHEST,Blocks.TRAPPED_CHEST,Blocks.ENDER_CHEST,
                Blocks.BARREL,Blocks.END_PORTAL_FRAME,Blocks.RESPAWN_ANCHOR,Blocks.GLASS,Blocks.GLASS_PANE));
        for (var block : List.of(Blocks.OBSIDIAN,Blocks.CRYING_OBSIDIAN,Blocks.STONE,Blocks.DEEPSLATE,
                Blocks.NETHERRACK,Blocks.END_STONE)) {
            if (ClearanceTools.matchingSlot(body,block.defaultBlockState())<0) breaking.add(block);
        }
        var spec=base.edit().bans(base.bans().plus(new BlockBans(breaking,Set.of(),Set.of())));
        if (range!=null) {
            var band=PositionCosts.builder().forbid(PositionCosts.Use.STAND,
                    cell -> !range.contains(BlockPos.getY(cell)+1)).build();
            spec.positions(base.positions().plus(band));
        }
        return spec.build();
    }
}
