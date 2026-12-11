package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BlocksAttacks;

/** A usable shield in one hand, raised through the server's normal item-use path. */
record ShieldGuard(InteractionHand hand, BlocksAttacks protection) {
    static final int BLOCK_ORDER_MARGIN = 1;

    static ShieldGuard inHand(NumenPlayer body) {
        if (!TacticalSettings.shieldEnabled()) {
            return null;
        }
        ShieldGuard offhand = inHand(body, InteractionHand.OFF_HAND);
        return offhand != null ? offhand : inHand(body, InteractionHand.MAIN_HAND);
    }

    private static ShieldGuard inHand(NumenPlayer body, InteractionHand hand) {
        ItemStack stack = body.getItemInHand(hand);
        return usable(body, stack) ? new ShieldGuard(hand, stack.get(DataComponents.BLOCKS_ATTACKS)) : null;
    }

    static boolean usable(NumenPlayer body, ItemStack stack) {
        return TacticalSettings.shieldEnabled() && stack.is(Items.SHIELD)
                && stack.has(DataComponents.BLOCKS_ATTACKS) && !body.getCooldowns().isOnCooldown(stack);
    }

    static boolean canBlockInTime(int ticks, int remainingDelay) {
        return remainingDelay == 0 || ticks >= remainingDelay + BLOCK_ORDER_MARGIN;
    }

    int delay() {
        return protection.blockDelayTicks();
    }

    int remaining(NumenPlayer body) {
        return using(body) ? Math.max(0, delay() - body.getTicksUsingItem()) : delay();
    }

    boolean using(NumenPlayer body) {
        return body.isUsingItem() && body.getUsedItemHand() == hand && body.getUseItem().is(Items.SHIELD);
    }

    boolean raise(NumenPlayer body) {
        if (!using(body)) {
            body.stopUsingItem();
            body.gameMode.useItem(body, body.level(), body.getItemInHand(hand), hand);
        }
        return using(body);
    }

    static void release(NumenPlayer body, InteractionHand hand) {
        if (hand != null && body.isUsingItem() && body.getUsedItemHand() == hand && body.getUseItem().is(Items.SHIELD)) {
            body.stopUsingItem();
        }
    }
}
