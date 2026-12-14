package com.strata.navigation;

import com.dwinovo.numen.api.entity.DigTime;
import com.dwinovo.numen.api.entity.Hotbar;
import com.dwinovo.numen.api.entity.Mouse;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A two-block air pocket. Only the door placed by this operation may be dismantled. */
public final class DoorSupport {
    public enum Result { RUNNING, DONE, FAILED }

    private final BlockPos lower;
    private DoorBlock placed;
    private Level level;
    private int uses;
    private int before;
    private int pickupTicks;
    private int digTicks;

    public DoorSupport(BlockPos lower) {
        this.lower = lower.immutable();
    }

    public static boolean site(NumenPlayer body, BlockPos lower) {
        Level world = body.level();
        if (world.isOutsideBuildHeight(lower.below()) || world.isOutsideBuildHeight(lower.above())
                || !world.getWorldBorder().isWithinBounds(lower)
                || !world.getChunkSource().hasChunk(lower.getX() >> 4, lower.getZ() >> 4)) return false;
        BlockPos floor = lower.below();
        BlockState support = world.getBlockState(floor);
        if (!support.isFaceSturdy(world, floor, Direction.UP) || support.getFluidState().is(FluidTags.LAVA)) return false;
        for (BlockPos pos : new BlockPos[]{lower, lower.above()}) {
            BlockState state = world.getBlockState(pos);
            if (!state.isAir() && !(state.is(net.minecraft.world.level.block.Blocks.WATER) && state.canBeReplaced())) {
                return false;
            }
        }
        return true;
    }

    public static boolean hasDoor(NumenPlayer body) {
        return inBag(body) != null;
    }

    static DoorBlock inBag(NumenPlayer body) {
        DoorBlock available = null;
        for (int i = 0; i < body.getInventory().getContainerSize(); i++) {
            ItemStack stack = body.getInventory().getItem(i);
            if (stack.getItem() instanceof BlockItem item && item.getBlock() instanceof DoorBlock door) {
                if (!door.defaultBlockState().requiresCorrectToolForDrops()) return door;
                available = door;
            }
        }
        return available;
    }

    public static boolean canPlace(NumenPlayer body, BlockPos lower) {
        DoorBlock door = inBag(body);
        return door != null && allowed(body, lower, door.asItem());
    }

    static boolean allowed(NumenPlayer body, BlockPos lower, Item door) {
        Level world = body.level();
        return site(body, lower)
                && Permission.judge(body, Action.useBlock(lower.below(), world.getBlockState(lower.below()))).allowed()
                && Permission.judge(body, Action.place(lower, world.getBlockState(lower), door)).allowed()
                && Permission.judge(body, Action.place(lower.above(), world.getBlockState(lower.above()), door)).allowed();
    }

    public Result place(NumenPlayer body) {
        return place(body, null);
    }

    Result place(NumenPlayer body, Vec3 floorHit) {
        if (placed != null) return intact(body) ? Result.DONE : Result.FAILED;
        DoorBlock door = inBag(body);
        if (door == null || ++uses > 10 || !allowed(body, lower, door.asItem())) return Result.FAILED;
        Result result = floorHit == null ? placeOnFloor(body, lower, door) : placeOnFloor(body, lower, door, floorHit);
        if (result == Result.DONE && body.level().getBlockState(lower.above()).is(door)) {
            placed = door;
            level = body.level();
            return Result.DONE;
        }
        return result == Result.DONE ? Result.FAILED : result;
    }

    static Result placeOnFloor(NumenPlayer body, BlockPos at, Block block) {
        // Face away from the nearest edge when already in the cell, leaving the panel behind the player.
        Vec3 center = Vec3.atBottomCenterOf(at);
        Vec3 offset = body.position().subtract(center).multiply(1, 0, 1);
        if (offset.lengthSqr() < 0.16) center = center.add(offset.normalize().scale(0.44));
        return placeOnFloor(body, at, block, center.add(0, -0.01, 0));
    }

    private static Result placeOnFloor(NumenPlayer body, BlockPos at, Block block, Vec3 floorHit) {
        if (!body.hotbar().grip(block.asItem()).ready()) return Result.FAILED;
        body.look().at(floorHit);
        var hit = body.mouse().on(at.below());
        if (hit == null || hit.getDirection() != Direction.UP) return Result.FAILED;
        boolean shift = body.isShiftKeyDown();
        body.setShiftKeyDown(true);
        Mouse.Use use;
        try {
            use = body.mouse().usePath();
        } finally {
            body.setShiftKeyDown(shift);
        }
        if (use instanceof Mouse.Use.Waiting) return Result.RUNNING;
        return body.level().getBlockState(at).is(block) ? Result.DONE : Result.FAILED;
    }

    public boolean intact(NumenPlayer body) {
        return placed != null && level == body.level() && level.getBlockState(lower).is(placed)
                && level.getBlockState(lower.above()).is(placed);
    }

    public static Vec3 inside(Level world, BlockPos lower) {
        var shape = world.getBlockState(lower).getCollisionShape(world, lower);
        return shape.isEmpty() ? Vec3.atBottomCenterOf(lower) : inside(lower, shape.bounds());
    }

    static Vec3 inside(BlockPos lower, AABB panel) {
        // Halfway between the edge of the door panel and the opposite face of the block.
        double x = panel.minX > 0 ? panel.minX / 2 : (1 + panel.maxX) / 2;
        double z = panel.minZ > 0 ? panel.minZ / 2 : (1 + panel.maxZ) / 2;
        return new Vec3(lower.getX() + (panel.getXsize() < 1 ? x : 0.5), lower.getY(),
                lower.getZ() + (panel.getZsize() < 1 ? z : 0.5));
    }

    public Result recover(NumenPlayer body) {
        if (placed == null || level != body.level()) return Result.FAILED;
        if (pickupTicks != 0) {
            if (body.isCreative() || count(body) > before) return Result.DONE;
            return ++pickupTicks <= 24 ? Result.RUNNING : Result.FAILED;
        }
        if (!intact(body)) return Result.FAILED;
        BlockState state = level.getBlockState(lower);
        if (!Permission.judge(body, Action.breakBlock(lower, state)).allowed()) return Result.FAILED;
        if (digTicks == 0) {
            before = count(body);
            Tool tool = bestTool(body, state);
            if (tool.ticks == Integer.MAX_VALUE) return Result.FAILED;
            body.hotbar().hold(tool.slot);
            digTicks = tool.ticks + 24;
        }
        var center = state.getCollisionShape(level, lower).bounds().move(lower).getCenter();
        body.look().at(center);
        if (body.mouse().on(lower) == null || --digTicks < 1) {
            body.mouse().release();
            return Result.FAILED;
        }
        var strike = body.mouse().dig();
        if (strike instanceof Mouse.Strike.Refused || strike instanceof Mouse.Strike.Missed) {
            body.mouse().release();
            return Result.FAILED;
        }
        if (!level.getBlockState(lower).is(placed)) {
            body.mouse().release();
            pickupTicks = 1;
        }
        return Result.RUNNING;
    }

    private int count(NumenPlayer body) {
        return body.getInventory().countItem(placed.asItem());
    }

    record Tool(int slot, int ticks) {}

    static Tool bestTool(NumenPlayer body, BlockState state) {
        DigTime.Mining mining = DigTime.Mining.of(body);
        var items = body.getInventory().getNonEquipmentItems();
        int slot = body.getInventory().getSelectedSlot();
        int best = Integer.MAX_VALUE;
        for (int i = 0; i <= items.size(); i++) {
            boolean offhand = i == items.size();
            ItemStack stack = offhand ? body.getOffhandItem() : items.get(i);
            int ticks = DigTime.ticks(mining, body.isCreative(), stack, state, body.isEyeInFluid(FluidTags.WATER),
                    body.onGround());
            if (ticks < best) {
                best = ticks;
                slot = offhand ? Hotbar.OFFHAND : i;
            }
        }
        return new Tool(slot, best);
    }
}
