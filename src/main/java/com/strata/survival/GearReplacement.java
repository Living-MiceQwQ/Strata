package com.strata.survival;

import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;
import com.strata.StrataMod;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.GameType;

import java.util.List;
import java.util.Map;

/** Fills just the slot vacated by a break, after Minecraft finishes the durability change. */
public final class GearReplacement {
    private static final List<TagKey<Item>> TOOL_TYPES = List.of(ItemTags.PICKAXES, ItemTags.AXES,
            ItemTags.SWORDS, ItemTags.SHOVELS, ItemTags.HOES);

    private long seenBreaks;
    private ItemStack checkedGlider = ItemStack.EMPTY;

    private GearReplacement() {}

    public static void tick(MinecraftServer server) {
        for (var player : server.getPlayerList().getPlayers()) {
            if (player instanceof NumenPlayer body) {
                com.strata.api.Observation.of(body);
                com.strata.pickup.PickupDecisions.of(body);
                body.state(GearReplacement.class, GearReplacement::new).check(body);
            }
        }
    }

    private void check(NumenPlayer body) {
        long mark = body.brokenGearMark();
        if (!body.isAlive() || body.gameMode.getGameModeForPlayer() != GameType.SURVIVAL) {
            seenBreaks = mark;
            checkedGlider = ItemStack.EMPTY;
            return;
        }
        if (mark != seenBreaks) {
            for (var broken : body.brokenGearSince(seenBreaks)) {
                if (body.getItemBySlot(broken.slot()).isEmpty()) {
                    replace(body, broken.slot(), broken.item(), ItemStack.EMPTY, true);
                }
            }
            seenBreaks = mark;
        }
        ItemStack chest = body.getItemBySlot(EquipmentSlot.CHEST);
        if (!chest.has(DataComponents.GLIDER) || !chest.nextDamageWillBreak()) {
            checkedGlider = ItemStack.EMPTY;
        } else if (!EnchantmentHelper.has(chest, EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE)) {
            boolean firstCheck = chest != checkedGlider;
            checkedGlider = chest;
            replace(body, EquipmentSlot.CHEST, chest.getItem(), chest, firstCheck);
        }
    }

    public static boolean readyShield(NumenPlayer body) {
        if (!body.getOffhandItem().isEmpty() || body.isUsingItem() || body.containerMenu != body.inventoryMenu
                || body.getMainHandItem().is(net.minecraft.world.item.Items.SHIELD)
                || body.gameMode.getGameModeForPlayer() != GameType.SURVIVAL) return false;
        var shield = net.minecraft.world.item.Items.SHIELD;
        if (body.getCooldowns().isOnCooldown(shield.getDefaultInstance())) return false;
        replace(body, EquipmentSlot.OFFHAND, shield, ItemStack.EMPTY, false);
        return body.getOffhandItem().is(shield);
    }

    private static void replace(NumenPlayer body, EquipmentSlot slot, Item broken, ItemStack spent,
                                boolean reportFailure) {
        var inventory = body.getInventory();
        ItemStack original = broken.getDefaultInstance();
        var target = body.mouse().pressing();
        var block = target == null ? null : body.level().getBlockState(target);
        int bestSlot = -1;
        int durability = 0;
        var carried = inventory.getNonEquipmentItems();
        for (int index = 0; index < carried.size(); index++) {
            ItemStack spare = carried.get(index);
            int remaining = spare.getMaxDamage() - spare.getDamageValue();
            if (remaining <= durability || !compatible(original, spare, slot) || (spare.getCount() > 1 && !spent.isEmpty())) {
                continue;
            }
            if (slot == EquipmentSlot.MAINHAND && block != null && original.isCorrectToolForDrops(block)
                    && !spare.isCorrectToolForDrops(block)) {
                continue;
            }
            bestSlot = index;
            durability = remaining;
        }
        if (bestSlot < 0) {
            if (reportFailure) {
                reportMissing(body, broken, slot);
            }
            return;
        }
        ItemStack spare = inventory.removeItem(bestSlot, 1);
        body.setItemSlot(slot, spare);
        if (!spent.isEmpty()) {
            inventory.setItem(bestSlot, spent);
        }
        inventory.setChanged();
        body.containerMenu.broadcastChanges();
        StrataMod.LOG.info("[strata-gear] {} replaced {} in {} with {}",
                body.getScoreboardName(), BuiltInRegistries.ITEM.getKey(broken), slot.getName(),
                BuiltInRegistries.ITEM.getKey(spare.getItem()));
    }

    private static boolean compatible(ItemStack worn, ItemStack spare, EquipmentSlot slot) {
        if (spare.isEmpty() || spare.isBroken()) {
            return false;
        }
        if (worn.has(DataComponents.GLIDER)) {
            return spare.has(DataComponents.GLIDER) && !spare.nextDamageWillBreak()
                    && spare.get(DataComponents.EQUIPPABLE) != null && spare.get(DataComponents.EQUIPPABLE).slot() == slot;
        }
        if (slot.isArmor()) {
            var equip = spare.get(DataComponents.EQUIPPABLE);
            return equip != null && equip.slot() == slot && !spare.has(DataComponents.GLIDER);
        }
        return spare.is(worn.getItem()) || TOOL_TYPES.stream().anyMatch(tag -> worn.is(tag) && spare.is(tag));
    }

    private static void reportMissing(NumenPlayer body, Item item, EquipmentSlot slot) {
        String name = BuiltInRegistries.ITEM.getKey(item).getPath().replace('_', ' ');
        NumenEvents.emit(body, EventTypes.REFLEX, Map.of("reflex", "gear_replacement"),
                "My " + name + " in " + slot.getName() + " wore out and I have no compatible spare.", false);
    }
}
