package com.strata.navigation;

import com.dwinovo.numen.api.entity.Controls;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.pathing.search.Goal;
import com.dwinovo.numen.pathing.search.Goals;
import com.dwinovo.numen.pathing.spec.BlockBans;
import com.dwinovo.numen.pathing.spec.RouteSpec;
import com.dwinovo.numen.pathing.world.Semantics;
import com.google.common.collect.MapMaker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Numen preserves block restrictions when it replans. Weak identity keys isolate concurrent walks. */
public final class PortalTravel {
    private static final Map<BlockBans, Block> PORTALS = new MapMaker().weakKeys().makeMap();

    public static RouteSpec allow(RouteSpec ordinary, Block block) {
        if (block != Blocks.END_PORTAL && block != Blocks.END_GATEWAY && block != Blocks.NETHER_PORTAL) {
            return ordinary;
        }
        BlockBans protectedPortal = ordinary.bans().plus(new BlockBans(Set.of(block), Set.of(block), Set.of()));
        PORTALS.put(protectedPortal, block);
        return ordinary.edit().bans(protectedPortal).build();
    }

    public static int mask(RouteSpec spec, Block block, int mask) {
        return PORTALS.get(spec.bans()) == block ? mask & ~Semantics.bit(Semantics.Kind.HAZARD) : mask;
    }

    private final ResourceKey<Level> origin;
    private final BlockPos target;
    private final List<BlockPos> frames = new ArrayList<>();
    private int ticks;

    public PortalTravel(NumenPlayer player, BlockPos target) {
        this.target = target;
        origin = player.level().dimension();
        if (!player.level().getBlockState(target).is(Blocks.END_PORTAL)) return;
        // The portal plane over lava has no solid footing. A frame is the last standable cell.
        for (BlockPos cell : BlockPos.betweenClosed(target.offset(-2, 0, -2), target.offset(2, 0, 2))) {
            if (!player.level().getBlockState(cell).is(Blocks.END_PORTAL)) continue;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos rim = cell.relative(side);
                if (player.level().getBlockState(rim).is(Blocks.END_PORTAL_FRAME)) frames.add(rim);
            }
        }
    }

    public Goal approach(Goal original) {
        return frames.isEmpty() ? original : Goals.anyOf(frames.stream()
                .map(pos -> (Goal) Goals.at(pos.above())).toList());
    }

    public boolean crossed(NumenPlayer player) {
        return player.level().dimension() != origin;
    }

    public boolean onRim(NumenPlayer player) {
        if (ticks > 0) return true;
        BlockPos feet = player.blockPosition();
        return player.onGround() && frames.stream().anyMatch(frame -> feet.getX() == frame.getX()
                && feet.getZ() == frame.getZ() && Math.abs(player.getY() - frame.getY() - 1) < 0.3);
    }

    public boolean enter(NumenPlayer player) {
        player.controls().releaseAll();
        if (++ticks > 60 || !player.level().getBlockState(target).is(Blocks.END_PORTAL)
                || player.distanceToSqr(target.getCenter()) > 25) return false;
        player.look().faceToward(target.getX() + 0.5, target.getZ() + 0.5);
        player.controls().press(Controls.Key.FORWARD);
        return true;
    }
}
