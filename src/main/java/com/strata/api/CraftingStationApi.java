package com.strata.api;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.api.sdk.Fn;
import com.dwinovo.numen.api.sdk.Pending;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import com.dwinovo.numen.task.MouseButton;
import com.dwinovo.numen.tools.BlockActionOps;
import com.dwinovo.numen.tools.Clicks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;

import java.util.ArrayList;
import java.util.List;

/** Live world queries and the native interaction used by the inventory module. */
public final class CraftingStationApi {
    public static final String GROUP = "craft_state";
    public static final String OPEN = "strata." + GROUP + ".open";
    private static final List<BlockPos> OFFSETS = List.of(
            new BlockPos(1, 0, 0), new BlockPos(-1, 0, 0), new BlockPos(0, 0, 1), new BlockPos(0, 0, -1),
            new BlockPos(1, 0, 1), new BlockPos(-1, 0, 1), new BlockPos(1, 0, -1), new BlockPos(-1, 0, -1));

    private CraftingStationApi() {}

    @Fn("Find adjacent cells that can hold a crafting table.")
    @SuppressWarnings("deprecation") // Use the same support predicate as the original inventory module.
    public static List<BlockPos> sites(ServerCall call) {
        NumenPlayer body = call.her();
        var level = body.level();
        BlockPos feet = body.blockPosition();
        List<BlockPos> result = new ArrayList<>();
        for (BlockPos offset : OFFSETS) {
            BlockPos cell = feet.offset(offset);
            AABB space = new AABB(cell);
            if (level.getChunkSource().hasChunk(cell.getX() >> 4, cell.getZ() >> 4)
                    && level.getWorldBorder().isWithinBounds(cell)
                    && level.getBlockState(cell).isAir() && level.getBlockState(cell.below()).isSolid()
                    && !space.intersects(body.getBoundingBox()) && level.isUnobstructed(body, Shapes.create(space))) {
                result.add(cell);
            }
        }
        return result;
    }

    public record Station(@Doc("The crafting table cell.") BlockPos cell) {}

    @Fn("Open the crafting table at this cell.")
    public static Pending<Clicks.Pressed> open(ServerCall call, Station args) {
        BlockPos cell = args.cell();
        if (!call.her().level().getBlockState(cell).is(Blocks.CRAFTING_TABLE)) {
            throw new ApiError(ErrorKind.NOT_FOUND, "No crafting table at " + cell.toShortString(), null);
        }
        return call.sync(BlockActionOps.interactAt(call, MouseButton.RIGHT, cell, 0, null, false));
    }
}
