package com.strata.tactics;

import java.util.WeakHashMap;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import com.dwinovo.numen.api.entity.NumenPlayer;

/** Read-only observation of the randomized ready delay. Do not change the mob's AI. */
public final class CrossbowTiming {
    private record Ready(long tick, int delay) {}
    private static final WeakHashMap<Mob, Ready> READY = new WeakHashMap<>();
    private CrossbowTiming() {}

    public static void observe(Mob mob, int delay) {
        if (AutomaticThreats.targetOf(mob) instanceof NumenPlayer)
            READY.put(mob, new Ready(mob.level().getGameTime(), delay));
    }

    static int draw(Mob mob, ItemStack stack) {
        if (!CrossbowItem.isCharged(stack))
            return mob.isUsingItem()
                    ? 20 + Math.max(0, CrossbowItem.getChargeDuration(stack, mob) - mob.getTicksUsingItem())
                    : 100;
        Ready ready = READY.get(mob);
        if (ready != null && mob.level().getGameTime() - ready.tick <= 2)
            return Math.max(0, ready.delay);
        return mob.getViewVector(1).dot(
                       AutomaticThreats.targetOf(mob).getEyePosition().subtract(mob.getEyePosition()).normalize())
                        > 0.96
                ? 1
                : 100;
    }
}
