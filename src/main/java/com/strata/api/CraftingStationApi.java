package com.strata.api;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.dwinovo.numen.permission.Verdict;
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
import net.minecraft.core.Direction;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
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

    @Fn("Reachable crafting table sites. Check adjacent cells first, then clear sites within reach.")
    public static List<BlockPos> sites(ServerCall call) {
        NumenPlayer body = call.her();
        BlockPos feet = body.blockPosition();
        List<BlockPos> result = new ArrayList<>();
        for (BlockPos offset : OFFSETS) {
            BlockPos cell = feet.offset(offset);
            if (usable(body, cell)) result.add(cell);
        }
        if (result.isEmpty()) {
            int range = Math.min(5, (int) Math.ceil(body.blockInteractionRange()));
            for (BlockPos cell : BlockPos.withinManhattan(feet, range, 0, range)) {
                if (Math.abs(cell.getX() - feet.getX()) <= 1 && Math.abs(cell.getZ() - feet.getZ()) <= 1) continue;
                if (usable(body, cell)) result.add(cell.immutable());
                if (result.size() == 4) break;
            }
        }
        return result;
    }

    @Fn("Adjacent cells occupied by a single ordinary diggable block over a solid floor, clearable for a crafting table.")
    public static List<BlockPos> clearableSites(ServerCall call) {
        NumenPlayer body = call.her();
        var level = body.level();
        BlockPos feet = body.blockPosition();
        List<BlockPos> result = new ArrayList<>();
        for (BlockPos offset : OFFSETS) {
            BlockPos cell = feet.offset(offset);
            BlockPos floor = cell.below();
            if (!level.getChunkSource().hasChunk(cell.getX() >> 4, cell.getZ() >> 4)
                    || !level.getWorldBorder().isWithinBounds(cell) || !level.isInWorldBounds(cell)) continue;
            var state = level.getBlockState(cell);
            if (state.isAir() || !state.getFluidState().isEmpty() || state.hasBlockEntity()) continue;
            float speed = state.getDestroySpeed(level, cell);
            if (speed < 0.0f || speed > 4.0f) continue;
            if (!level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)) continue;
            if (com.strata.tactics.SpawnerPolicy.protectedAt(body, cell)) continue;
            if (state.requiresCorrectToolForDrops() && com.strata.navigation.ClearanceTools.matchingSlot(body, state) < 0) continue;
            if (Permission.judge(body, Action.breakBlock(cell, state)).kind() == Verdict.Kind.DENY) continue;
            if (Permission.judge(body, Action.place(cell, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Items.CRAFTING_TABLE)).kind() == Verdict.Kind.DENY) continue;
            result.add(cell.immutable());
            if (result.size() == 4) break;
        }
        return result;
    }

    public record LuaErrorNote(@Doc("Lua module function name") String fn, @Doc("Error kind") String kind) {}

    @Fn("Internal: record a Lua module error for program receipt summary.")
    public static void note_error(ServerCall call, LuaErrorNote note) {
        if (note == null || note.fn() == null || note.fn().isBlank()) return;
        String callId = call.callId();
        if (callId == null) return;
        int hash = callId.lastIndexOf('#');
        String programId = hash > 0 ? callId.substring(0, hash) : callId;
        com.strata.agent.ProgramSummary.recordLuaError(programId, note.fn(), note.kind() == null ? "failed" : note.kind());
    }

    private static boolean usable(NumenPlayer body, BlockPos cell) {
        var level = body.level();
        var floor = cell.below();
        var space = new AABB(cell);
        if (!level.getChunkSource().hasChunk(cell.getX() >> 4, cell.getZ() >> 4)
                || !level.getWorldBorder().isWithinBounds(cell) || !level.isInWorldBounds(cell)
                || !level.getBlockState(cell).isAir()
                || !level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)
                || space.intersects(body.getBoundingBox()) || !level.isUnobstructed(body, Shapes.create(space))) return false;
        var eye = body.getEyePosition();
        var ray = level.clip(new ClipContext(eye, Vec3.atCenterOf(floor).add(0, 0.49, 0),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, body));
        return ray.getType() == HitResult.Type.BLOCK && ray.getDirection() == Direction.UP
                && floor.equals(ray.getBlockPos()) && eye.distanceTo(ray.getLocation()) <= body.blockInteractionRange()
                && Permission.judge(body, Action.place(cell, level.getBlockState(cell), Items.CRAFTING_TABLE)).kind() != Verdict.Kind.DENY
                && Permission.judge(body, Action.useBlock(cell, Blocks.CRAFTING_TABLE.defaultBlockState())).kind() != Verdict.Kind.DENY;
    }

    public record RecipeRequest(@Doc("Crafting recipe ID") String recipe) {}

    @Fn("Number of executions possible in the next batch.")
    public static int capacity(ServerCall call, RecipeRequest request) {
        var body = call.her();
        var key = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.RECIPE,
                net.minecraft.resources.Identifier.parse(request.recipe()));
        var found = body.level().recipeAccess().byKey(key).orElse(null);
        if (found == null || !(found.value() instanceof net.minecraft.world.item.crafting.CraftingRecipe recipe)
                || recipe.isSpecial()) return 0;
        var ingredients = com.strata.mixin.CraftAccess.strata$ingredients(recipe);
        if (ingredients.isEmpty()) return 0;
        var pool = com.strata.mixin.CraftAccess.strata$pool(body.inventoryMenu, body);
        // A large attempted batch can exhaust the entire pool on the first of several
        // identical slots. Test smaller sizes independently, using the native allocator.
        int upper = Math.min(64, pool.values().stream().mapToInt(Integer::intValue).sum() / ingredients.size());
        for (int n = upper; n > 0; n--) {
            if (com.strata.mixin.CraftAccess.strata$batch(ingredients,pool,n) == n) return n;
        }
        return 0;
    }

    public record Reserve(@Doc("Recipe ID") String recipe, @Doc("Executions to reserve") int runs) {}

    @Fn("A table can be made without consuming the requested recipe materials.")
    public static boolean spare(ServerCall call, Reserve request) {
        var body = call.her();
        var key = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.RECIPE,
                net.minecraft.resources.Identifier.parse(request.recipe()));
        var found = body.level().recipeAccess().byKey(key).orElse(null);
        if (found == null || !(found.value() instanceof net.minecraft.world.item.crafting.CraftingRecipe recipe)
                || recipe.isSpecial() || request.runs()<1 || request.runs()>64) return false;
        var ingredients = com.strata.mixin.CraftAccess.strata$ingredients(recipe);
        var pool = new java.util.HashMap<>(com.strata.mixin.CraftAccess.strata$pool(body.inventoryMenu,body));
        // Simulate the same per-cell choices as the native grid, including mixed plank stacks.
        var tableKey = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.RECIPE,
                net.minecraft.resources.Identifier.withDefaultNamespace("crafting_table"));
        var table = body.level().recipeAccess().byKey(tableKey).orElse(null);
        if (table == null || !(table.value() instanceof net.minecraft.world.item.crafting.CraftingRecipe workbench))
            return false;
        var cost = com.strata.mixin.CraftAccess.strata$ingredients(workbench);
        if (cost.size() != 4 || ingredients.isEmpty()) return false;
        for (var ingredient : cost) {
            var pick = com.strata.mixin.CraftAccess.strata$pick(ingredient,pool);
            if (pick == null || !pick.getDefaultInstance().is(net.minecraft.tags.ItemTags.PLANKS)) return false;
            pool.merge(pick,-1,Integer::sum);
        }
        int left = request.runs();
        while (left > 0) {
            int batch = com.strata.mixin.CraftAccess.strata$batch(ingredients,pool,left);
            if (batch < 1) return false;
            for (var ingredient : ingredients) {
                var pick = com.strata.mixin.CraftAccess.strata$pick(ingredient,pool);
                if (pick == null || pool.merge(pick,-batch,Integer::sum) < 0) return false;
            }
            left -= batch;
        }
        return true;
    }

    public record Cooking(@Doc("Input") String item, @Doc("Count") int count) {}
    public record Load(int additional, int duration, String output, int window, BlockPos pos) {}

    @Fn("Check the actual menu input, recipe, output type and available space.")
    public static Load check(ServerCall call, Cooking request) {
        var body = call.her();
        if (!(body.containerMenu instanceof net.minecraft.world.inventory.AbstractFurnaceMenu menu)
                || !(menu.getSlot(0).container instanceof net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity furnace))
            throw new ApiError(ErrorKind.NOT_FOUND,"Expected a furnace",null);
        var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.parse(request.item()));
        var sample = body.getInventory().getNonEquipmentItems().stream().filter(s -> s.is(item)).findFirst().orElse(item.getDefaultInstance());
        var input = menu.getSlot(0).getItem();
        if (!input.isEmpty() && !net.minecraft.world.item.ItemStack.isSameItemSameComponents(input,sample))
            throw new ApiError(ErrorKind.FAILED,"Furnace input occupied by another item",null);
        var recipeInput = new net.minecraft.world.item.crafting.SingleRecipeInput(sample);
        var type = ((com.strata.mixin.FurnaceMenuAccess)menu).strata$recipeType();
        var recipe = body.level().recipeAccess().getRecipeFor(type,recipeInput,body.level()).orElseThrow(
                () -> new ApiError(ErrorKind.BAD_ARGUMENT,"No matching recipe in this furnace",null)).value();
        var result = recipe.assemble(recipeInput,body.level().registryAccess());
        var output = menu.getSlot(2).getItem();
        if (result.isEmpty() || (!output.isEmpty() && !net.minecraft.world.item.ItemStack.isSameItemSameComponents(result,output)))
            throw new ApiError(ErrorKind.FAILED,"Incompatible furnace output",null);
        int room = (result.getMaxStackSize()-output.getCount())/result.getCount();
        int capacity = Math.min(sample.getMaxStackSize(),room)-input.getCount();
        return new Load(Math.min(request.count(),Math.max(0,capacity)),recipe.cookingTime(),
                net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(result.getItem()).toString(),
                menu.containerId,furnace.getBlockPos());
    }

    public record FuelRequest(@Doc("Fuel item ID") String fuel, @Doc("Proposed input count") int additional, @Doc("Recipe duration") java.util.Optional<Integer> duration) {}
    public record Budget(int input, int progress, int remaining, int need, int available, int capacity) {}

    @Fn("Remaining cooking time and fuel required for the open furnace.")
    public static Budget fuel(ServerCall call, FuelRequest request) {
        var body=call.her();
        if (!(body.containerMenu instanceof net.minecraft.world.inventory.AbstractFurnaceMenu menu)
                || !(menu.getSlot(0).container instanceof com.strata.mixin.FurnaceAccess furnace))
            throw new ApiError(ErrorKind.NOT_FOUND,"Open a furnace first",null);
        var data=((com.strata.mixin.FurnaceMenuAccess)menu).strata$data();
        var id=net.minecraft.resources.Identifier.tryParse(request.fuel());
        if (id==null) throw new ApiError(ErrorKind.BAD_ARGUMENT,"Invalid fuel ID",null);
        var item=net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(id);
        var stack=item.getDefaultInstance();
        var fuels=body.level().fuelValues();
        int burn=furnace.strata$burn(fuels,stack);
        if (burn<=0) throw new ApiError(ErrorKind.BAD_ARGUMENT,"Not a furnace fuel: "+id,null);
        var loaded=menu.getSlot(1).getItem();
        int available=data.get(0)+(loaded.isEmpty()?0:loaded.getCount()*furnace.strata$burn(fuels,loaded));
        int count=menu.getSlot(0).getItem().getCount() + Math.clamp(request.additional(), 0, 64);
        int duration=Math.max(1,request.duration().orElse(data.get(3)));
        int need=com.strata.navigation.SurvivalPolicy.fuel(count,duration,data.get(2),available,burn);
        int capacity=loaded.isEmpty()?stack.getMaxStackSize():loaded.is(item)?loaded.getMaxStackSize()-loaded.getCount():0;
        if (need>0) com.strata.StrataMod.LOG.info("[strata-furnace] input={} burn={} available={} need={}",count,burn,available,need);
        return new Budget(count,data.get(2),Math.max(0,count*duration-data.get(2)),need,
                body.getInventory().countItem(item),capacity);
    }

    @Fn("Find a free inventory slot in this merchant session before choosing.")
    public static int destination(ServerCall call) {
        var body=call.her();
        if (!(body.containerMenu instanceof net.minecraft.world.inventory.MerchantMenu menu)
                || !menu.stillValid(body) || !menu.getCarried().isEmpty()) return -1;
        for (var slot:menu.slots) {
            if (slot.container==body.getInventory() && !slot.hasItem()) return slot.index;
        }
        return -1;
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
