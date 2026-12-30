package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.*;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import java.util.*;

public final class SpawnerPolicy {
    public static final Codec<Map<String,Boolean>> CODEC = Codec.unboundedMap(Codec.STRING,Codec.BOOL);
    private static final Set<String> DEFAULT = Set.of("zombie","skeleton","spider","cave_spider","silverfish");
    public final Map<String,Boolean> overrides = new HashMap<>();
    public static SpawnerPolicy of(NumenPlayer b) {
        return b.state(SpawnerPolicy.class, SpawnerPolicy::new);
    }

    private final Map<BlockPos,Long> seen = new HashMap<>();
    private net.minecraft.world.level.Level dimension;

    private long nextScan;
    public void observe(NumenPlayer b) {
        if (dimension == b.level() && nextScan > b.level().getGameTime()) return;
        if (dimension != b.level()) {
            dimension = b.level();
            seen.clear();
        }
        nextScan = b.level().getGameTime()+20;
        var feet=b.blockPosition();
        for (var pos : BlockPos.betweenClosed(feet.offset(-5,-3,-5),feet.offset(5,3,5))) {
            if (b.level().hasChunkAt(pos) && b.level().getBlockState(pos).is(Blocks.SPAWNER)
                    && b.look().point(pos)!=null && !protectedAt(b,pos)) remember(b,pos);
        }
    }

    public void remember(NumenPlayer b, BlockPos pos) {
        if (dimension != b.level()) {
            dimension = b.level();
            seen.clear();
        }
        seen.put(pos.immutable(), dimension.getGameTime()+1200);
    }

    public Set<Long> hazards(NumenPlayer b) {
        if (dimension != b.level() || seen.isEmpty()) return Set.of();
        seen.entrySet().removeIf(e -> e.getValue() <= dimension.getGameTime()
                || dimension.hasChunkAt(e.getKey()) && !dimension.getBlockState(e.getKey()).is(Blocks.SPAWNER));
        var cells = new HashSet<Long>();
        for (var pos : seen.keySet())
            for (var cell : BlockPos.betweenClosed(pos.offset(-2,-2,-2),pos.offset(2,2,2)))
                cells.add(cell.asLong());
        return cells;
    }

    public boolean permits(String mob) {
        return overrides.getOrDefault(mob, DEFAULT.contains(mob));
    }

    public record Rule(@Doc("Minecraft mob type, e.g. zombie.") String mob,
                       @Doc("break, keep, default or get") String mode) {}

    @Fn("Set or inspect a normal spawner rule before exploring. Trial and unidentified spawners are protected.")
    @Example("strata.spawners.rule('zombie','keep')")
    public static String rule(ServerCall call, Rule rule) {
        var policy = of(call.her());
        String mob = rule.mob().replaceFirst("^minecraft:", "");
        if (!mob.matches("[a-z0-9_]{1,64}")) throw new ApiError(ErrorKind.BAD_ARGUMENT,"Use a Minecraft mob ID",null);
        switch (rule.mode()) {
            case "break","keep" -> policy.overrides.put(mob,rule.mode().equals("break"));
            case "default" -> policy.overrides.remove(mob);
            case "get" -> {}
            default -> throw new ApiError(ErrorKind.BAD_ARGUMENT,"Use break, keep, default or get",null);
        }
        return policy.permits(mob) ? "break" : "keep";
    }

    public static boolean protectedAt(NumenPlayer body, BlockPos pos) {
        var level = body.level();
        var state = level.getBlockState(pos);
        if (state.is(Blocks.TRIAL_SPAWNER)) return true;
        if (!state.is(Blocks.SPAWNER)) return false;
        if (!(level.getBlockEntity(pos) instanceof SpawnerBlockEntity spawner)) return true;
        var data = spawner.saveWithoutMetadata(level.registryAccess());
        var id = data.getCompoundOrEmpty("SpawnData").getCompoundOrEmpty("entity").getStringOr("id","");
        if (!id.startsWith("minecraft:") || !of(body).permits(id.substring(10))) return true;
        for (var entry : data.getListOrEmpty("SpawnPotentials")) {
            var candidate = entry.asCompound().orElseGet(net.minecraft.nbt.CompoundTag::new).getCompoundOrEmpty("data")
                    .getCompoundOrEmpty("entity").getStringOr("id","");
            if (!id.equals(candidate)) return true;
        }
        return false;
    }
}
