package com.strata.survival;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;

/** Leave the final point on a mendable item for repair. Never change the actual stack damage. */
public final class GearDurability {
    private GearDurability() {}

    public static int usable(ItemStack stack) {
        int left = stack.getMaxDamage() - stack.getDamageValue();
        if (left <= 0) return 0;
        if (stack.isDamageableItem()) {
            for (var enchantment : stack.getEnchantments().keySet()) {
                if (enchantment.is(Enchantments.MENDING)) return left - 1;
            }
        }
        return left;
    }

    public static boolean reserved(ItemStack stack) {
        return !stack.isEmpty() && stack.nextDamageWillBreak() && !stack.isBroken() && usable(stack) == 0;
    }

    public static boolean protectedItem(net.minecraft.world.entity.player.Player player, ItemStack stack) {
        return player instanceof com.dwinovo.numen.api.entity.NumenPlayer body
                && body.gameMode.getGameModeForPlayer() == net.minecraft.world.level.GameType.SURVIVAL && reserved(stack);
    }

    // Only filter picks for equipping. Inventory inspection, transfers and repair still see the item.
    public static java.util.Optional<com.dwinovo.numen.api.entity.Stacks.Pick> equipPick(
            net.minecraft.server.level.ServerPlayer body, java.util.Optional<com.dwinovo.numen.api.entity.Stacks.Pick> pick) {
        if (pick.isEmpty() || !protectedItem(body, pick.get().sample())) return pick;
        var items = body.getInventory().getNonEquipmentItems();
        for (int i = 0; i < items.size(); i++) {
            var stack = items.get(i);
            if (stack.is(pick.get().sample().getItem()) && !reserved(stack) && !stack.isBroken()) {
                return java.util.Optional.of(new com.dwinovo.numen.api.entity.Stacks.Pick(
                        java.util.List.of(i), stack.copy(), stack.getCount()));
            }
        }
        return java.util.Optional.empty();
    }
}
