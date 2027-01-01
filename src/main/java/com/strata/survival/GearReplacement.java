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

/** Replace broken equipment or swap a spent glider or mendable item into its spare's slot. */
public final class GearReplacement {
    private static final List<EquipmentSlot> SLOTS = List.of(EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND,
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET);
    private static final List<TagKey<Item>> TOOL_TYPES = List.of(ItemTags.PICKAXES, ItemTags.AXES,
            ItemTags.SWORDS, ItemTags.SHOVELS, ItemTags.HOES);

    private long seenBreaks;
    private final Map<EquipmentSlot, ItemStack> checked = new java.util.EnumMap<>(EquipmentSlot.class);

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
            checked.clear();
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
        for (EquipmentSlot slot : SLOTS) {
            ItemStack worn = body.getItemBySlot(slot);
            boolean glider = slot == EquipmentSlot.CHEST && worn.has(DataComponents.GLIDER) && worn.nextDamageWillBreak();
            if (!glider && !GearDurability.reserved(worn)) {
                checked.remove(slot);
                continue;
            }
            if (body.getUseItem() == worn) body.stopUsingItem();
            if (slot.isArmor() && EnchantmentHelper.has(worn, EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE)) continue;
            boolean firstCheck = checked.put(slot, worn) != worn;
            replace(body, slot, worn.getItem(), worn, firstCheck);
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
        int bestSlot = bestSpare(inventory.getNonEquipmentItems(), original, spent, slot, block);
        if (bestSlot < 0) {
            if (GearDurability.reserved(spent)) {
                int storage = storageSlot(inventory.getNonEquipmentItems(), inventory.getSelectedSlot(), slot);
                if (storage < 0 && slot.isArmor()
                        && (body.getOffhandItem().isEmpty() || body.getMainHandItem().isEmpty())) {
                    int move = storageSlot(inventory.getNonEquipmentItems(), inventory.getSelectedSlot(),
                            EquipmentSlot.OFFHAND);
                    if (move >= 0) {
                        EquipmentSlot hand = body.getOffhandItem().isEmpty()
                                ? EquipmentSlot.OFFHAND : EquipmentSlot.MAINHAND;
                        body.setItemSlot(hand, inventory.removeItemNoUpdate(move));
                        storage = move;
                    }
                }
                if (storage >= 0) {
                    ItemStack swap = inventory.getItem(storage);
                    inventory.setItem(storage, spent);
                    body.setItemSlot(slot, swap);
                    inventory.setChanged();
                    body.containerMenu.broadcastChanges();
                    checkedNotice(body, broken, slot, true);
                } else if (reportFailure) {
                    checkedNotice(body, broken, slot, false);
                }
                return;
            }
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

    static int storageSlot(List<ItemStack> items, int selected, EquipmentSlot slot) {
        // Leave the held slot empty and prefer storage outside the hotbar.
        for (int i = 9; i < items.size(); i++) if (items.get(i).isEmpty()) return i;
        for (int i = 0; i < Math.min(9, items.size()); i++) {
            if (i != selected && items.get(i).isEmpty()) return i;
        }
        if (slot.isArmor()) return -1;
        // A full bag can still exchange a hand item with a harmless non-tool.
        for (int i = items.size() - 1; i >= 0; i--) {
            ItemStack stack = items.get(i);
            if (i != selected && !stack.isDamageableItem() && !stack.has(DataComponents.EQUIPPABLE)
                    && stack.getItem() instanceof net.minecraft.world.item.BlockItem) return i;
        }
        for (int i = items.size() - 1; i >= 0; i--) {
            if (i != selected && !GearDurability.reserved(items.get(i)) && !items.get(i).isBroken()) return i;
        }
        return -1;
    }

    private static void checkedNotice(NumenPlayer body, Item item, EquipmentSlot slot, boolean stored) {
        String name = BuiltInRegistries.ITEM.getKey(item).getPath().replace('_', ' ');
        NumenEvents.emit(body, EventTypes.REFLEX, Map.of("reflex", "gear_replacement"),
                "My " + name + " in " + slot.getName() + " has 1 durability left and needs Mending. "
                        + (stored ? "Stowed for repair." : "No free storage. Free a slot for it."), false);
    }

    static int bestSpare(List<ItemStack> carried, ItemStack original, ItemStack spent, EquipmentSlot slot,
                         net.minecraft.world.level.block.state.BlockState block) {
        int bestSlot = -1;
        int durability = 0;
        for (int index = 0; index < carried.size(); index++) {
            ItemStack spare = carried.get(index);
            if (spare == spent || spare.isEmpty()) continue;
            int remaining = GearDurability.usable(spare);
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
        return bestSlot;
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
