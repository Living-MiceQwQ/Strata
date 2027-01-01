package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.StrataMod;
import com.strata.tactics.VexOrderTask;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Projectile.class)
abstract class CombatArrowMixin {
    @Unique private boolean strata$tracked;

    @Inject(method = "shoot", at = @At("RETURN"))
    private void strata$launch(double x, double y, double z, float speed, float scatter, CallbackInfo ci) {
        if ((Object)this instanceof AbstractArrow arrow && arrow.getOwner() instanceof NumenPlayer b) {
            var order = VexOrderTask.attackOwner(b);
            if (order == null) return;
            strata$tracked = true;
            order.launched(arrow);
        }
    }

    @Inject(method = "onHit", at = @At("HEAD"))
    private void strata$firstContact(HitResult hit, CallbackInfo ci) {
        if (!strata$tracked) return;
        strata$tracked = false;
        var arrow = (Projectile)(Object)this;
        if (arrow.getOwner() instanceof NumenPlayer body) {
            var order = VexOrderTask.attackOwner(body);
            if (order != null) order.contacted(arrow,hit);
        }
        StrataMod.LOG.info("[strata-arrow] id={} tick={} first={} at={}", arrow.getUUID(),
                arrow.level().getGameTime(), hit instanceof EntityHitResult e ? e.getEntity().getUUID() : hit.getType(),
                hit.getLocation());
    }
}
