package com.strata.navigation;

import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

/** A reversible exchange. Restoring an old inventory snapshot would duplicate consumed or moved items. */
public final class FlightControl {
    private static final EquipmentSlot CHEST = EquipmentSlot.CHEST;
    private ItemStack previous, equipped;
    private int slot;
    private boolean restore, landing;
    private long cruising = Long.MIN_VALUE;
    private Object level;

    public static FlightControl of(NumenPlayer b) {
        return b.state(FlightControl.class, FlightControl::new);
    }

    public boolean cruising(NumenPlayer b) {
        return b.level() == level && cruising >= b.level().getGameTime() - 1;
    }

    public void cruise(NumenPlayer b) {
        level = b.level();
        cruising = b.level().getGameTime();
    }

    public static int life(ItemStack stack) {
        if (!LivingEntity.canGlideUsing(stack,CHEST)) return 0;
        return stack.isDamageableItem() ? Math.max(0,stack.getMaxDamage()-stack.getDamageValue()-1) : Integer.MAX_VALUE;
    }

    public static boolean safeRocket(ItemStack stack) {
        var data = stack.get(DataComponents.FIREWORKS);
        return stack.is(Items.FIREWORK_ROCKET) && (data == null || data.explosions().isEmpty());
    }

    private static boolean locked(ItemStack item) {
        return EnchantmentHelper.has(item,EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE);
    }

    public static int wings(NumenPlayer b, int required) {
        var chest = b.getItemBySlot(CHEST);
        if (life(chest) >= required) return -1;
        if (locked(chest) || b.containerMenu != b.inventoryMenu || !b.inventoryMenu.getCarried().isEmpty()) return -2;
        var items = b.getInventory().getNonEquipmentItems();
        int best = -2;
        for (int i=0; i<items.size(); i++) {
            var stack = items.get(i);
            if (life(stack) >= required && stack.getCount()==1 && !locked(stack)) {
                best = i;
                required = life(stack);
            }
        }
        return best;
    }

    public boolean equip(NumenPlayer b, int required) {
        int pick = wings(b,required);
        if (pick < 0) return pick == -1;
        if (equipped != null || b.isFallFlying()) return false;
        slot = pick;
        previous = b.getItemBySlot(CHEST);
        equipped = b.getInventory().getItem(slot);
        exchange(b,slot,equipped,previous);
        return life(b.getItemBySlot(CHEST)) >= required;
    }

    private static void exchange(NumenPlayer b, int slot, ItemStack wear, ItemStack store) {
        b.getInventory().setItem(slot,store);
        b.setItemSlot(CHEST,wear);
        b.getInventory().setChanged();
        b.inventoryMenu.broadcastChanges();
    }

    public boolean needsLanding(NumenPlayer b) {
        return landing && b.level()==level && b.isFallFlying();
    }

    public void finish(NumenPlayer b) {
        landing = b.isFallFlying() && b.level()==level;
        cruising = Long.MIN_VALUE;
        restore = equipped != null;
        settle(b);
    }

    public void settle(NumenPlayer b) {
        if (b.onGround() || b.isInWater() || b.level()!=level || !b.isAlive()) landing=false;
        if (!restore || !b.isAlive() || b.isFallFlying() || !(b.onGround() || b.isInWater())
                || b.inventoryMenu != b.containerMenu) return;
        if (b.getItemBySlot(CHEST) == equipped && !locked(equipped)) {
            var items = b.getInventory().getNonEquipmentItems();
            if (items.get(slot) != previous) {
                slot = -1;
                for (int i=0;i<items.size();i++) if (items.get(i) == previous) { slot=i; break; }
            }
            if (slot >= 0) exchange(b,slot,previous,equipped);
        }
        restore = false;
        previous = equipped = null;
    }
}
