package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Optional;

/** Read-only item selection used by the tactical adapter. */
final class VexLoadout {

    private VexLoadout() {}

    static boolean carries(NumenPlayer body, Item item) {
        if (body.getOffhandItem().is(item)) {
            return true;
        }
        for (int slot = 0; slot < body.getInventory().getContainerSize(); slot++) {
            if (body.getInventory().getItem(slot).is(item)) {
                return true;
            }
        }
        return false;
    }

    static Optional<Item> healingItem(NumenPlayer body) {
        Item[] preferred = {Items.ENCHANTED_GOLDEN_APPLE, Items.GOLDEN_APPLE};
        for (Item item : preferred) {
            if (carries(body, item)) {
                return Optional.of(item);
            }
        }
        for (int slot = 0; slot < body.getInventory().getContainerSize(); slot++) {
            ItemStack stack = body.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.get(DataComponents.FOOD) != null) {
                return Optional.of(stack.getItem());
            }
        }
        return body.getOffhandItem().get(DataComponents.FOOD) == null
                ? Optional.empty()
                : Optional.of(body.getOffhandItem().getItem());
    }

    static Optional<Item> rangedItem(NumenPlayer body) {
        if (carries(body, Items.CROSSBOW)) {
            return Optional.of(Items.CROSSBOW);
        }
        if (carries(body, Items.BOW)) {
            return Optional.of(Items.BOW);
        }
        return Optional.empty();
    }
}
