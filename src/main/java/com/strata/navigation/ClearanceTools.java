package com.strata.navigation;

import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.entity.BodyAction;
import com.dwinovo.numen.api.entity.Hotbar;
import com.dwinovo.numen.api.entity.Mouse;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.CompanionTickDispatcher;
import com.dwinovo.numen.api.task.TaskRecord;
import com.dwinovo.numen.api.task.TaskState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class ClearanceTools {
    private static final String MISSING_TOOL_EVENT = "strata_clearance_tool";
    private static NumenApi events;

    private ClearanceTools() {}

    public static void register(NumenApi numen) {
        numen.registerEventType(MISSING_TOOL_EVENT, false);
        events = numen;
    }

    public static Mouse.Strike dig(NumenPlayer body, BlockPos pos, Consumer<BodyAction> recordAction,
                                   Supplier<Mouse.Strike> strike) {
        BlockState state = body.level().getBlockState(pos);
        if (body.isCreative()
                || body.getMainHandItem().isCorrectToolForDrops(state)) {
            return strike.get();
        }

        int slot = matchingSlot(body, state);
        if (slot >= 0) {
            body.hotbar().hold(slot).ifPresent(recordAction);
        } else if (!state.requiresCorrectToolForDrops()
                && body.getMainHandItem().isDamageableItem()
                && !ToolSelection.isEffective(body.getMainHandItem(), state)) {
            int safe = ToolSelection.safeNonDamageableSlot(body.getInventory().getNonEquipmentItems());
            if (safe >= 0) {
                body.hotbar().hold(safe).ifPresent(recordAction);
            }
        }
        if (state.requiresCorrectToolForDrops() && !body.getMainHandItem().isCorrectToolForDrops(state)) {
            report(body,pos,state);
            return new Mouse.Strike.Refused(pos,Mouse.Refusal.SERVER);
        }
        Mouse.Strike result = strike.get();
        if (result instanceof Mouse.Strike.Swinging swing && swing.pressed()
                && SurvivalPolicy.warn(body.getMainHandItem().isCorrectToolForDrops(state),
                        state.getDestroyProgress(body,body.level(),pos))) {
            report(body, pos, state);
        }
        return result;
    }

    // Numen has already made its speed-based choice. Look for a matching tool if needed.
    public static int matchingSlot(NumenPlayer body, BlockState state) {
        var carried = body.getInventory().getNonEquipmentItems();
        for (int slot = 0; slot < carried.size(); slot++) {
            if (carried.get(slot).isCorrectToolForDrops(state)) {
                return slot;
            }
        }
        return body.getOffhandItem().isCorrectToolForDrops(state) ? Hotbar.OFFHAND : -1;
    }

    static void report(NumenPlayer body, BlockPos pos, BlockState state) {
        TaskRecord<?> task = CompanionTickDispatcher.currentTaskFor(body.getUUID());
        if (events == null || !(task instanceof ClearanceNotices notices) || task.getState() != TaskState.RUNNING
                || !EventTypes.isRegistered(MISSING_TOOL_EVENT) || !notices.strata$firstToolShortage(state.getBlock())) {
            return;
        }

        String block = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        String tool = requiredTool(state);
        String taskId = task.publicId();
        events.emit(body, MISSING_TOOL_EVENT,
                Map.of("task_id", taskId, "block", block, "pos", pos.toShortString()),
                "No suitable tool to clear %s. Need %s. Clearance may be slow."
                        .formatted(block, tool), false);
    }

    static String requiredTool(BlockState state) {
        String tool;
        if (state.is(BlockTags.MINEABLE_WITH_PICKAXE)) {
            tool = "pickaxe";
        } else if (state.is(BlockTags.MINEABLE_WITH_SHOVEL)) {
            tool = "shovel";
        } else if (state.is(BlockTags.MINEABLE_WITH_AXE)) {
            tool = "axe";
        } else if (state.is(BlockTags.MINEABLE_WITH_HOE)) {
            tool = "hoe";
        } else if (new ItemStack(Items.SHEARS).isCorrectToolForDrops(state)) {
            return new ItemStack(Items.WOODEN_SWORD).isCorrectToolForDrops(state) ? "shears or a sword" : "shears";
        } else if (new ItemStack(Items.WOODEN_SWORD).isCorrectToolForDrops(state)) {
            return "a sword";
        } else {
            return "a tool compatible with that block";
        }
        if (state.is(BlockTags.NEEDS_DIAMOND_TOOL)) {
            return "a diamond-tier " + tool + " or better";
        }
        if (state.is(BlockTags.NEEDS_IRON_TOOL)) {
            return "an iron-tier " + tool + " or better";
        }
        if (state.is(BlockTags.NEEDS_STONE_TOOL)) {
            return "a stone-tier " + tool + " or better";
        }
        return tool.equals("axe") ? "an axe" : "a " + tool;
    }
}
