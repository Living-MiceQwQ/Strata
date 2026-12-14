package com.strata.tactics;

import com.strata.mixin.ShulkerAccess;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.AbstractDragonSittingPhase;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Shulker;

/** Restrict native weapon choice only during a target's projectile-resistant phase. */
public enum CombatTargets {
    NORMAL, MELEE, HOLD;

    public static CombatTargets of(Entity target) {
        if (target == null) {
            return NORMAL;
        }
        boolean protectedPhase = target instanceof WitherBoss wither && wither.isPowered()
                || target instanceof EnderDragon dragon
                && dragon.getPhaseManager().getCurrentPhase() instanceof AbstractDragonSittingPhase
                || target instanceof Shulker shulker && ((ShulkerAccess) shulker).strata$isClosed();
        return of(target.getType(), protectedPhase);
    }

    static CombatTargets of(EntityType<?> type, boolean protectedPhase) {
        if (type == EntityType.ENDERMAN || type == EntityType.BREEZE
                || protectedPhase && (type == EntityType.WITHER || type == EntityType.ENDER_DRAGON)) {
            return MELEE;
        }
        return protectedPhase && type == EntityType.SHULKER ? HOLD : NORMAL;
    }
}
