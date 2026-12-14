package com.strata.navigation;

import com.dwinovo.numen.api.entity.Mouse;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.tools.CraftOps;
import com.dwinovo.numen.tools.MenuOps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;

import static com.strata.navigation.DoorSupport.Result;

/** Emergency crafting at an actual workbench, including the player's 2×2 and the cost of each use. */
final class DoorCraft {
    private final DoorMaterials materials;
    private final BlockPos table;
    private final List<Map.Entry<Item, Integer>> logs;
    private final int ticks;
    private int converted;
    private boolean madeTable;

    private DoorCraft(DoorMaterials materials, BlockPos table, boolean place) {
        this.materials = materials;
        this.table = table;
        logs = List.copyOf(materials.convert().entrySet());
        ticks = logs.size() + (materials.table().isEmpty() ? 0 : 1) + (place ? 5 : 0) + 6;
    }

    int ticks() {
        return ticks;
    }

    static DoorCraft plan(NumenPlayer body, BlockPos door, Vec3 from) {
        Vec3 eye = from.add(0, body.getEyeHeight(), 0);
        BlockPos table = station(body, eye);
        var materials = DoorMaterials.plan(body.getInventory().getNonEquipmentItems(), table != null);
        if (materials == null || !DoorSupport.allowed(body, door, materials.door())) return null;
        if (table != null) return new DoorCraft(materials, table, false);

        for (Direction side : Direction.Plane.HORIZONTAL) {
            var site = door.relative(side);
            var support = site.below();
            if (DoorSupport.site(body, site)
                    && visible(body, eye, support)
                    && Permission.judge(body, Action.place(site, body.level().getBlockState(site), Items.CRAFTING_TABLE)).allowed()
                    && Permission.judge(body, Action.useBlock(support, body.level().getBlockState(support))).allowed()) {
                return new DoorCraft(materials, site, true);
            }
        }
        return null;
    }

    private static BlockPos station(NumenPlayer body, Vec3 eye) {
        int range = (int) Math.ceil(body.blockInteractionRange());
        for (BlockPos at : BlockPos.withinManhattan(BlockPos.containing(eye), range, range, range)) {
            if (!body.level().getChunkSource().hasChunk(at.getX() >> 4, at.getZ() >> 4)) continue;
            var state = body.level().getBlockState(at);
            if (state.is(Blocks.CRAFTING_TABLE) && visible(body, eye, at)
                    && Permission.judge(body, Action.useBlock(at, state)).allowed()) return at.immutable();
        }
        return null;
    }

    private static boolean visible(NumenPlayer body, Vec3 eye, BlockPos target) {
        var ray = body.level().clip(new ClipContext(eye, Vec3.atCenterOf(target),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, body));
        return ray.getType() == HitResult.Type.BLOCK && target.equals(ray.getBlockPos())
                && eye.distanceTo(ray.getLocation()) <= body.blockInteractionRange();
    }

    Result tick(NumenPlayer body) {
        if (body.containerMenu != body.inventoryMenu) return Result.FAILED;
        try {
            if (converted < logs.size()) {
                var batch = logs.get(converted++);
                int count = CraftOps.craft(BuiltInRegistries.ITEM.getKey(batch.getKey()), batch.getValue(), body).crafted();
                return count >= batch.getValue() ? Result.RUNNING : Result.FAILED;
            }
            if (!materials.table().isEmpty() && !madeTable) {
                madeTable = true;
                return makeTable(body) ? Result.RUNNING : Result.FAILED;
            }
            if (!body.level().getBlockState(table).is(Blocks.CRAFTING_TABLE)) {
                if (!DoorSupport.site(body, table)) return Result.FAILED;
                return DoorSupport.placeOnFloor(body, table, Blocks.CRAFTING_TABLE) == Result.FAILED
                        ? Result.FAILED : Result.RUNNING;
            }
            body.look().at(Vec3.atCenterOf(table));
            if (body.mouse().on(table) == null) return Result.FAILED;
            boolean shifted = body.isShiftKeyDown();
            body.setShiftKeyDown(false);
            try {
                if (body.mouse().use(false) instanceof Mouse.Use.Waiting) return Result.RUNNING;
                if (!(body.containerMenu instanceof CraftingMenu)) return Result.FAILED;
                CraftOps.craft(BuiltInRegistries.ITEM.getKey(materials.door()), 1, body);
                return DoorSupport.hasDoor(body) ? Result.DONE : Result.FAILED;
            } finally {
                if (body.containerMenu instanceof CraftingMenu) body.closeContainer();
                body.setShiftKeyDown(shifted);
            }
        } catch (ApiError refused) {
            return Result.FAILED;
        }
    }

    // Numen's generic station recipe takes the largest stack first. Keep the six reserved planks.
    private boolean makeTable(NumenPlayer body) {
        var menu = body.inventoryMenu;
        if (!menu.getCarried().isEmpty()) return false;
        for (int i = 1; i <= 4; i++) if (menu.getSlot(i).hasItem()) return false;
        try {
            for (int i = 1; i <= 4; i++) {
                Item item = materials.table().get(i - 1);
                for (var slot : menu.slots) {
                    if (slot.container == body.getInventory() && slot.getContainerSlot() < 36
                            && slot.getItem().is(item)) {
                        MenuOps.dripInto(menu, body, slot.index, i, 1);
                        break;
                    }
                }
                if (!menu.getSlot(i).getItem().is(item)) return false;
            }
            if (!menu.getSlot(0).getItem().is(Items.CRAFTING_TABLE)) return false;
            menu.clicked(0, 0, ClickType.QUICK_MOVE, body);
            return body.getInventory().countItem(Items.CRAFTING_TABLE) > 0;
        } finally {
            for (int i = 1; i <= 4; i++) {
                if (menu.getSlot(i).hasItem()) menu.clicked(i, 0, ClickType.QUICK_MOVE, body);
            }
        }
    }
}
