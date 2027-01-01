package com.strata.tactics;

import com.dwinovo.numen.api.combat.RangedWeapon;
import com.dwinovo.numen.api.combat.RangedWeapons;
import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ChargedProjectiles;
import vexbot.EffectiveSettings;
import vexbot.bot.ai.WeaponSelector;
import vexbot.bot.ai.WeaponSelector.WeaponType;

/** Inventory and hit boxes that native Vex's living-target controller cannot see. */
final class RangedSupport {
    private RangedSupport() {}

    static int available(NumenPlayer body) {
        if (!enabled(body)) {
            return -1;
        }
        if (usable(body, body.getMainHandItem())) {
            return body.getInventory().getSelectedSlot();
        }
        var inventory = body.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            if (usable(body, inventory.getItem(slot))) {
                return slot;
            }
        }
        return -1;
    }

    static boolean enabled(NumenPlayer body) {
        return TacticalSettings.rangedEnabled() && EffectiveSettings.of(body.getScoreboardName()).useBows();
    }

    static boolean usable(NumenPlayer body, ItemStack stack) {
        if (com.strata.survival.GearDurability.protectedItem(body, stack)) return false;
        WeaponType type = WeaponSelector.getType(stack);
        if (type != WeaponType.BOW && type != WeaponType.CROSSBOW) {
            return false;
        }
        RangedWeapon weapon = RangedWeapons.of(stack).orElse(null);
        if (weapon == null || weapon.readiness(body, stack) == RangedWeapon.Readiness.EMPTY) {
            return false;
        }
        ChargedProjectiles loaded = stack.getOrDefault(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY);
        return loaded.isEmpty() ? body.getProjectile(stack).is(ItemTags.ARROWS)
                : loaded.getItems().stream().allMatch(projectile -> projectile.is(ItemTags.ARROWS));
    }
}
