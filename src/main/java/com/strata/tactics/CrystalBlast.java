package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Gate;
import com.dwinovo.numen.api.permission.Permission;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

/** Upper bound on 1.21.11 ServerExplosion.calculateExplodedPositions for a power-6 end crystal.
 *  Use the strongest possible ray in every direction, without consuming world RNG or loading chunks. */
final class CrystalBlast {
    private static final Vec3[] STEPS = steps();

    private CrystalBlast() {}

    static boolean canDetonate(NumenPlayer body, EndCrystal crystal) {
        var gate = Permission.gateFor(body);
        return gate.judgeLive(Action.attack(crystal), body.level()).allowed()
                && (PlayerCombat.unrestrictedBreak(body.getUUID())
                || permitted(body, gate, crystal.position(), null));
    }

    static boolean canPlaceCrystal(NumenPlayer body, BlockPos base) {
        var level = body.level();
        var gate = Permission.gateFor(body);
        var state = level.getBlockState(base);
        boolean seeding = !state.is(Blocks.OBSIDIAN) && !state.is(Blocks.BEDROCK);
        if (seeding && (!gate.judgeLive(Action.place(base, state, Items.OBSIDIAN), level).allowed()
                || !gate.judgeLive(Action.useBlock(base.below(), level.getBlockState(base.below())), level).allowed()))
            return false;
        var above = base.above();
        if (!gate.judgeLive(Action.place(above, level.getBlockState(above), Items.END_CRYSTAL), level).allowed()
                || !gate.judgeLive(Action.useBlock(base, seeding ? Blocks.OBSIDIAN.defaultBlockState() : state), level).allowed())
            return false;
        return PlayerCombat.unrestrictedBreak(body.getUUID())
                || permitted(body, gate, Vec3.atBottomCenterOf(above), seeding ? base : null);
    }

    private static boolean permitted(NumenPlayer body, Gate gate, Vec3 center, BlockPos plannedObsidian) {
        var level = body.level();
        return permitted(center, pos -> {
            if (!level.isInWorldBounds(pos)) return -1;
            if (!level.hasChunkAt(pos)) return Double.NaN;
            if (pos.equals(plannedObsidian)) return 1200;
            var state = level.getBlockState(pos);
            var fluid = state.getFluidState();
            return state.isAir() && fluid.isEmpty() ? -1
                    : Math.max(state.getBlock().getExplosionResistance(), fluid.getExplosionResistance());
        }, pos -> {
            var state = level.getBlockState(pos);
            var action = Action.breakBlock(pos, state);
            // Avoid counting every hypothetical block as a real rule hit. Only inventories need live facts.
            if (!state.hasBlockEntity()) return gate.judge(action, level).allowed();
            return !SpawnerPolicy.protectedAt(body, pos) && gate.judgeLive(action, level).allowed();
        });
    }

    /** Negative resistance means air. NaN means unknown terrain. Check each reachable block once. */
    static boolean permitted(Vec3 center, ToDoubleFunction<BlockPos> resistance, Predicate<BlockPos> mayBreak) {
        var checked = new LongOpenHashSet();
        var cache = new Long2FloatOpenHashMap(4096);
        cache.defaultReturnValue(Float.NaN);
        var pos = new BlockPos.MutableBlockPos();
        for (Vec3 step : STEPS) {
            double x = center.x, y = center.y, z = center.z;
            for (float power = 6f * (0.7f + 0.6f); power > 0; power -= 0.22500001f) {
                pos.set(x, y, z);
                long key = pos.asLong();
                float value = cache.get(key);
                if (Float.isNaN(value)) {
                    value = (float) resistance.applyAsDouble(pos);
                    if (Float.isNaN(value)) return false;
                    cache.put(key, value);
                }
                if (value >= 0) {
                    power -= (value + 0.3f) * 0.3f;
                    if (power > 0 && checked.add(key) && !mayBreak.test(pos)) return false;
                }
                x += step.x;
                y += step.y;
                z += step.z;
            }
        }
        return true;
    }

    private static Vec3[] steps() {
        var steps = new ArrayList<Vec3>();
        for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
            if (x > 0 && x < 15 && y > 0 && y < 15 && z > 0 && z < 15) continue;
            double dx = x / 15f * 2 - 1, dy = y / 15f * 2 - 1, dz = z / 15f * 2 - 1;
            double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
            steps.add(new Vec3(dx / length * 0.3f, dy / length * 0.3f, dz / length * 0.3f));
        }
        return steps.toArray(Vec3[]::new);
    }
}
