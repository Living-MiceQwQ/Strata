package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.entity.Controls.Key;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import java.util.List;

public final class RetreatDefense {
    private long holdUntil;
    private net.minecraft.world.InteractionHand raised;

    static Vec3 axis(float yaw) {
        double a = Math.toRadians(yaw);
        return new Vec3(-Math.sin(a), 0, Math.cos(a));
    }

    static Vec3 movement(NumenPlayer body) {
        var keys = body.controls();
        return axis(body.getYRot()).scale((keys.held(Key.FORWARD)?1:0)-(keys.held(Key.BACK)?1:0))
                .add(axis(body.getYRot()+90).scale((keys.held(Key.RIGHT)?1:0)-(keys.held(Key.LEFT)?1:0))).normalize();
    }

    private void face(NumenPlayer body, Mob mob) {
        Vec3 dir = movement(body);
        Vec3 contact = StrikePoint.melee(body,mob);
        body.look().at(contact == null ? mob.getBoundingBox().getCenter() : contact);
        double forward = dir.dot(axis(body.getYRot()));
        double right = dir.dot(axis(body.getYRot()+90));
        var k = body.controls();
        k.set(Key.FORWARD, forward > .38);
        k.set(Key.BACK, forward < -.38);
        k.set(Key.RIGHT, right > .38);
        k.set(Key.LEFT, right < -.38);
        if (forward < .92) k.release(Key.SPRINT);
    }

    public boolean holding() {
        return raised != null;
    }

    public void release(NumenPlayer body) {
        ShieldGuard.release(body, raised);
        raised = null;
        holdUntil = 0;
    }

    public void tick(NumenPlayer body, List<Mob> mobs) {
        Mob near = mobs.stream().filter(m -> m.isAlive() && !AutomaticThreats.hasRangedAttack(m)
                && body.distanceToSqr(m) < 25 && StrikePoint.visible(body,m))
                .min(java.util.Comparator.comparingDouble(m -> body.distanceToSqr(m))).orElse(null);
        if (near == null) {
            release(body);
            CombatEngagement.of(body).healDuringRetreat(mobs.isEmpty()?null:mobs.getFirst());
            return;
        }
        if (com.strata.body.BodySchedule.eating(body)) {
            // Keep a nearly finished bite. At immediate melee range yield only when a shield can take over.
            if (body.getUseItemRemainingTicks()<=5 || ShieldGuard.inHand(body)==null
                    || !CombatEngagement.of(body).exposedToMelee(near)) return;
            body.stopUsingItem();
        }
        var dir = near.position().subtract(body.position()).normalize();
        boolean flanked = mobs.stream().anyMatch(m -> body.distanceToSqr(m)<12
                && m.position().subtract(body.position()).normalize().dot(dir)<-.3);
        var shield = ShieldGuard.inHand(body);
        long now = body.level().getGameTime();
        double distance = body.distanceTo(near);
        if (shield != null && com.strata.navigation.SurvivalPolicy.guardMelee(
                body.getHealth(), mobs.size(), distance, flanked, now < holdUntil)
                && !body.mouse().digging()) {
            if (raised == null) holdUntil = now + shield.delay() + 4;
            face(body,near);
            if (shield.raise(body)) raised = shield.hand();
            if (TacticalSettings.combatMovementGuards()) Footing.protectBack(body,near);
            return;
        }
        release(body);
        if (!body.isUsingItem() && !body.mouse().digging() && StrikePoint.melee(body,near) != null
                && body.getAttackStrengthScale(0) >= .95 && VexTargeting.admits(body,near,false)
                && Permission.judge(body,Action.attack(near)).allowed()) {
            face(body,near);
            if (body.mouse().pick() instanceof net.minecraft.world.phys.EntityHitResult hit && hit.getEntity()==near)
                body.mouse().attack();
        }
    }
}
