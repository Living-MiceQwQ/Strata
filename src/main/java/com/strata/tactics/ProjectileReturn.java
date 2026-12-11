package com.strata.tactics;

import com.dwinovo.numen.api.entity.Mouse;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.BreezeWindCharge;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** A left click that can send a threatening projectile back using vanilla deflection. */
record ProjectileReturn(Projectile projectile, Vec3 aim, int ticks) {
    static boolean supports(Projectile projectile) {
        return projectile instanceof LargeFireball || projectile instanceof BreezeWindCharge;
    }

    static ProjectileReturn choose(NumenPlayer body, List<ProjectileForecast.Impact> impacts) {
        ProjectileReturn choice = null;
        Vec3 eye = body.getEyePosition();
        double reach = body.entityInteractionRange();
        for (var impact : impacts) {
            if (!(impact.source() instanceof Projectile projectile) || !supports(projectile)
                    || !projectile.isPickable() || projectile.getOwner() == body
                    || (choice != null && choice.ticks() <= impact.ticks())
                    || projectile.getBoundingBox().inflate(projectile.getPickRadius()).distanceToSqr(eye) >= reach * reach) {
                continue;
            }
            Vec3 aim = aimAt(body, projectile, eye, reach);
            if (aim != null && Permission.judge(body, Action.attack(projectile)).allowed()) {
                choice = new ProjectileReturn(projectile, aim, impact.ticks());
            }
        }
        return choice;
    }

    private static Vec3 aimAt(NumenPlayer body, Projectile projectile, Vec3 eye, double reach) {
        Vec3 back = projectile.getDeltaMovement().normalize().reverse();
        Entity shooter = projectile.getOwner();
        Vec3 towardShooter = shooter == null ? back
                : shooter.getBoundingBox().getCenter().subtract(projectile.position()).normalize();
        Vec3 towardBall = projectile.getBoundingBox().getCenter().subtract(eye).normalize();
        for (Vec3 direction : List.of(towardShooter, back, towardBall)) {
            if (direction.dot(back) > 0 && canPick(body, projectile, eye, direction.scale(reach))) {
                return eye.add(direction);
            }
        }
        return null;
    }

    private static boolean canPick(NumenPlayer body, Projectile projectile, Vec3 eye, Vec3 ray) {
        Vec3 end = body.level().clip(new ClipContext(eye, eye.add(ray), ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, body)).getLocation();
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(body, eye, end,
                body.getBoundingBox().expandTowards(ray).inflate(1),
                entity -> !entity.isSpectator() && entity.isPickable(), eye.distanceToSqr(end));
        return hit != null && hit.getEntity() == projectile && eye.distanceToSqr(hit.getLocation()) < eye.distanceToSqr(end);
    }

    boolean attack(NumenPlayer body) {
        float yaw = body.getYRot();
        float pitch = body.getXRot();
        body.look().at(aim);
        if (body.mouse().pick() instanceof EntityHitResult hit && hit.getEntity() == projectile
                && body.mouse().attack() instanceof Mouse.Blow.Landed && projectile.getOwner() == body) {
            return true;
        }
        body.look().turn(yaw, pitch);
        return false;
    }
}
