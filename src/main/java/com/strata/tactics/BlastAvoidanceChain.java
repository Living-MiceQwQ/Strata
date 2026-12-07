package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.api.task.reflex.Reflex;
import com.strata.StrataMod;
import com.strata.body.BodyPorts;
import com.strata.body.MoveIntent;
import com.strata.mixin.CreeperBlastAccess;
import com.strata.mixin.TntBlastAccess;
import com.strata.mixin.VexHealingAccess;
import com.strata.mixin.VexSwordPvpAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BlocksAttacks;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import vexbot.util.BotCommands;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.strata.tactics.BlastEscape.Blast;

/** Owns the body only while an active fuse requires blocking or an escape. */
public final class BlastAvoidanceChain implements Task, Reflex {
    public static final String ID = "strata_blast_avoidance";
    static final int BLOCK_ORDER_MARGIN = 1;
    private static final int BLAST_MOTION_PREVIEW = 4;
    private static final double SPRINT_BLOCKS_PER_TICK = 0.28;
    private static final double WALK_BLOCKS_PER_TICK = 0.21;
    private static final double SWIM_BLOCKS_PER_TICK = 0.13;

    private enum Mode { BLOCK, ESCAPE }

    private final Set<UUID> tracked = new HashSet<>();
    private List<Blast> threats = List.of();
    private Mode mode;
    private InteractionHand raisedShield;
    private VexDriver movement;
    private Vec3 heading;

    @Override
    public boolean canRun(NumenPlayer body) {
        if (!TacticalSettings.enabled() || body.reflexPaused(ID) || body.isSpectator() || body.isCreative()
                || !(body.level() instanceof ServerLevel level)) {
            return false;
        }
        threats = nearbyFuses(body, level);
        if (threats.isEmpty()) {
            return false;
        }
        Shield shield = shieldInHand(body);
        return mode == Mode.ESCAPE || shield == null
                || nextBlast(body.position()).ticks() <= shield.delay() + BLOCK_ORDER_MARGIN;
    }

    @Override
    public TaskState tick(NumenPlayer body) {
        Blast next = nextBlast(body.position());
        tracked.clear();
        threats.forEach(blast -> tracked.add(blast.id()));

        Shield shield = shieldInHand(body);
        if (shield != null && (mode == Mode.BLOCK || next.threatens(body.position()))
                && next.ticks() <= shield.delay() + BLOCK_ORDER_MARGIN
                && canBlockInTime(next.ticks(), shield.remaining(body)) && block(body, shield, next)) {
            recordMode(body, Mode.BLOCK, next);
        } else {
            releaseShield(body);
            recordMode(body, Mode.ESCAPE, next);
            escape(body);
        }
        return TaskState.RUNNING;
    }

    static boolean canBlockInTime(int ticks, int remainingDelay) {
        return remainingDelay == 0 || ticks >= remainingDelay + BLOCK_ORDER_MARGIN;
    }

    private Blast nextBlast(Vec3 position) {
        return threats.stream().min(Comparator.<Blast, Boolean>comparing(blast -> !blast.threatens(position))
                .thenComparingInt(Blast::ticks)
                .thenComparingDouble(blast -> blast.detonationCenter().distanceTo(position) - blast.radius()))
                .orElseThrow();
    }

    private List<Blast> nearbyFuses(NumenPlayer body, ServerLevel level) {
        List<Blast> blasts = new ArrayList<>();
        for (Creeper creeper : level.getEntities(EntityType.CREEPER,
                creeper -> creeper.isAlive() && (creeper.isIgnited() || creeper.getSwellDir() > 0))) {
            CreeperBlastAccess fuse = (CreeperBlastAccess) creeper;
            double radius = fuse.strata$explosionRadius() * (creeper.isPowered() ? 4.0 : 2.0);
            addIfThreatening(blasts, body, creeper, "creeper", creeper.position(), radius,
                    Math.max(1, fuse.strata$maxSwell() - fuse.strata$swell()));
        }
        for (PrimedTnt tnt : level.getEntities(EntityType.TNT, tnt -> !tnt.isRemoved())) {
            double radius = ((TntBlastAccess) tnt).strata$explosionPower() * 2.0;
            Vec3 center = new Vec3(tnt.getX(), tnt.getY(0.0625), tnt.getZ());
            addIfThreatening(blasts, body, tnt, "tnt", center, radius, Math.max(1, tnt.getFuse()));
        }
        return blasts;
    }

    private void addIfThreatening(List<Blast> blasts, NumenPlayer body, Entity source, String type, Vec3 center,
                                  double radius, int ticks) {
        if (radius <= 0) {
            return;
        }
        UUID id = source.getUUID();
        Vec3 velocity = source.getDeltaMovement();
        if (source.onGround()) {
            velocity = velocity.multiply(1, 0, 1);
        }
        Vec3 drift = velocity.scale(Math.min(ticks, BLAST_MOTION_PREVIEW));
        boolean alreadyTracked = tracked.contains(id);
        double reach = radius + drift.length();
        if (!alreadyTracked && center.distanceToSqr(body.position()) > reach * reach) {
            return;
        }
        Vec3 forecast = project(source, center, drift);
        Vec3 nextCenter = ticks == 1 ? forecast : project(source, center, velocity);
        Blast blast = new Blast(id, type, center, nextCenter, forecast, radius, ticks);
        if (alreadyTracked || blast.threatens(body.position())) {
            blasts.add(blast);
        }
    }

    private static Vec3 project(Entity entity, Vec3 from, Vec3 offset) {
        if (offset.lengthSqr() < 1e-6) {
            return from;
        }
        return entity.level().clip(new ClipContext(from, from.add(offset), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, entity)).getLocation();
    }

    private boolean block(NumenPlayer body, Shield shield, Blast blast) {
        if (movement != null) {
            movement.stop();
            movement = null;
            heading = null;
        }
        BodyPorts.of(body).move(MoveIntent.IDLE);
        faceBlast(body, blast);
        if (!shield.using(body)) {
            body.stopUsingItem();
            body.gameMode.useItem(body, body.level(), body.getItemInHand(shield.hand()), shield.hand());
        }
        if (shield.using(body)) {
            raisedShield = shield.hand();
            return true;
        }
        return false;
    }

    private static void faceBlast(NumenPlayer body, Blast blast) {
        body.look().at(blast.ticks() <= 1 ? blast.nextCenter() : blast.center());
    }

    private void escape(NumenPlayer body) {
        if (movement == null) {
            movement = new VexDriver(body);
        }
        VexSwordPvpAccess controller = movement.nativeActions();
        VexHealingAccess terrain = (VexHealingAccess) (Object) controller.strata$healing();
        double speed = body.getFoodData().hasEnoughFood() ? SPRINT_BLOCKS_PER_TICK : WALK_BLOCKS_PER_TICK;
        if (body.isInWater()) {
            speed = SWIM_BLOCKS_PER_TICK;
        }
        double horizon = Math.clamp(threats.stream().mapToInt(Blast::ticks).max().orElseThrow() * speed, 3, 10);
        BlastEscape.Route route = BlastEscape.choose(body.position(), threats, speed, heading,
                direction -> runway(body, terrain, direction, horizon));
        if (route == null) {
            BodyPorts.of(body).move(MoveIntent.IDLE);
            return;
        }
        heading = route.direction();
        Vec3 goal = body.position().add(heading.scale(route.distance()));
        body.look().at(new Vec3(goal.x, body.getEyeY(), goal.z));
        movement.run(null, () -> {
            BotCommands.setSprinting(body.level().getServer(), body.getScoreboardName(), true);
            controller.strata$pathFollower().chase(goal);
        });
    }

    private static double runway(NumenPlayer body, VexHealingAccess terrain, Vec3 direction, double horizon) {
        float yaw = (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
        if (!terrain.strata$isDirectionOpen(yaw)) {
            return 0;
        }
        Vec3 chest = body.position().add(0, 1.35, 0);
        var hit = body.level().clip(new ClipContext(chest, chest.add(direction.scale(horizon)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, body));
        return hit.getType() == HitResult.Type.MISS ? horizon : chest.distanceTo(hit.getLocation()) - body.getBbWidth();
    }

    private void recordMode(NumenPlayer body, Mode next, Blast blast) {
        if (mode != next) {
            mode = next;
            StrataMod.LOG.info("[strata-blast] {} body={} source={} fuse={} threats={}",
                    mode, body.getScoreboardName(), blast.type(), blast.ticks(), threats.size());
        }
    }

    private void releaseShield(NumenPlayer body) {
        if (raisedShield != null && body.isUsingItem() && body.getUsedItemHand() == raisedShield
                && body.getUseItem().is(Items.SHIELD)) {
            body.stopUsingItem();
        }
        raisedShield = null;
    }

    @Override
    public void stop(NumenPlayer body, StopReason why) {
        if (movement != null) {
            movement.stop();
            movement = null;
        }
        releaseShield(body);
        BodyPorts.of(body).move(MoveIntent.IDLE);
        if (mode != null) {
            StrataMod.LOG.info("[strata-blast] released body={} reason={}", body.getScoreboardName(), why);
        }
        mode = null;
        heading = null;
        tracked.clear();
        threats = List.of();
    }

    private static Shield shieldInHand(NumenPlayer body) {
        if (!TacticalSettings.shieldEnabled()) {
            return null;
        }
        Shield offhand = shieldInHand(body, InteractionHand.OFF_HAND);
        return offhand != null ? offhand : shieldInHand(body, InteractionHand.MAIN_HAND);
    }

    private static Shield shieldInHand(NumenPlayer body, InteractionHand hand) {
        ItemStack stack = body.getItemInHand(hand);
        BlocksAttacks blocks = stack.get(DataComponents.BLOCKS_ATTACKS);
        return stack.is(Items.SHIELD) && blocks != null && !body.getCooldowns().isOnCooldown(stack)
                ? new Shield(hand, blocks.blockDelayTicks()) : null;
    }

    private record Shield(InteractionHand hand, int delay) {
        boolean using(NumenPlayer body) {
            return body.isUsingItem() && body.getUsedItemHand() == hand && body.getUseItem().is(Items.SHIELD);
        }

        int remaining(NumenPlayer body) {
            return using(body) ? Math.max(0, delay - body.getTicksUsingItem()) : delay;
        }
    }

    @Override
    public String name() {
        return ID;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String describe() {
        return "侦测到即将引爆的苦力怕或 TNT 时撤离或举盾。";
    }
}
