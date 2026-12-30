package com.strata.tactics;

import com.dwinovo.numen.act.Ballistics;
import com.dwinovo.numen.act.BlockDigger;
import com.dwinovo.numen.api.combat.Aim;
import com.dwinovo.numen.api.combat.RangedWeapon;
import com.dwinovo.numen.api.combat.RangedWeapons;
import com.dwinovo.numen.api.entity.Mouse;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.entity.Reach;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.dwinovo.numen.api.permission.PlacedBlocks;
import com.dwinovo.numen.nav.Feet;
import com.dwinovo.numen.nav.Trip;
import com.dwinovo.numen.nav.Walking;
import com.dwinovo.numen.pathing.api.Snapshots;
import com.dwinovo.numen.pathing.drive.LiveWorld;
import com.dwinovo.numen.pathing.plan.DigRules;
import com.dwinovo.numen.pathing.plan.Stance;
import com.dwinovo.numen.pathing.plan.WorldView;
import com.dwinovo.numen.pathing.search.Goal;
import com.dwinovo.numen.pathing.search.Goals;
import com.dwinovo.numen.pathing.world.BodyStats;
import com.dwinovo.numen.pathing.world.Kinematics;
import com.dwinovo.numen.permission.Verdict;
import com.strata.body.BodyAction;
import com.strata.navigation.UnstableEdits;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** End crystals are not LivingEntity targets. Only the explicitly ordered crystal is eligible. */
final class CrystalAttack {
    private final NumenPlayer body;
    private final EndCrystal target;
    private final BlockDigger digger;
    private final LongSet tried = new LongOpenHashSet();
    private Trip trip;
    private RangedWeapon.Shot shot;
    private ItemStack drawing;
    private long impactAt;
    private BlockPos obstacle;
    private int approaches;
    private int lastWeapon = Integer.MIN_VALUE;
    private final AttackProgress meleeProgress = new AttackProgress();

    CrystalAttack(NumenPlayer body, EndCrystal target) {
        this.body = body;
        this.target = target;
        digger = new BlockDigger(body);
    }

    BodyAction tick() {
        if (target.isInvulnerable()) {
            return BodyAction.denied("This crystal is invulnerable.");
        }
        if (body.level().getGameTime() < impactAt) {
            body.controls().stop();
            return BodyAction.progress("Waiting for the arrow");
        }
        if (shot != null && drawing != body.getMainHandItem()) {
            stopDrawing();
        }
        if (CrystalSafety.safeStrike(body, target)) {
            body.look().at(target.getBoundingBox().getCenter());
            if (body.mouse().pick() instanceof EntityHitResult hit && hit.getEntity() == target) {
                stop();
                return body.mouse().attack() instanceof Mouse.Blow.Refused
                        ? BodyAction.denied("Could not strike the crystal.")
                        : BodyAction.progress("Striking the crystal from cover");
            }
        }

        // A bow can go from drawn to loaded, so use the current shot's flight just before release.
        int slot = shot == null ? RangedSupport.available(body) : body.getInventory().getSelectedSlot();
        if (lastWeapon != slot) {
            lastWeapon = slot;
            com.strata.StrataMod.LOG.info("[strata-crystal] body={} target={} weapon={} usableShot={} arrows={} distance={}",
                    body.getUUID(),target.getUUID(),slot < 0 ? "-" : body.getInventory().getItem(slot).getItem(),
                    slot >= 0,body.getInventory().getNonEquipmentItems().stream()
                        .filter(s -> s.is(net.minecraft.tags.ItemTags.ARROWS)).mapToInt(ItemStack::getCount).sum(),
                    body.distanceTo(target));
        }
        double range = 0;
        if (slot >= 0) {
            var stack = body.getInventory().getItem(slot);
            var weapon = RangedWeapons.of(stack).orElseThrow();
            range = RangedSupport.effectiveRange(body, stack);
            if (body.onGround() && body.distanceTo(target) > CrystalSafety.BLAST_RADIUS) {
                var flight = shot != null && shot.aboutToRelease() ? shot.flight() : weapon.flight(body, stack);
                Aim aim = Ballistics.findShot(body.level(), body, target, flight, range);
                if (aim != null && CrystalSafety.clearForShot(body.distanceTo(target),
                        body.getDeltaMovement().length(), aim.travelTicks())) {
                    stopTrip();
                    digger.cancel();
                    obstacle = null;
                    body.controls().stop();
                    return shoot(slot, weapon, stack, aim);
                }
            }
        }
        stopDrawing();
        if (obstacle != null) {
            return clearObstruction();
        }
        // Count actual attempts even when a failed approach ends on the same cell.
        if (range == 0) {
            meleeProgress.observe(body.distanceTo(target), 0, false, false);
            if (meleeProgress.exhausted()) {
                stop();
                return BodyAction.missed("No progress toward covered melee. Check bow and ammunition.");
            }
        }
        if (trip == null && approaches < 8 && !tried.contains(Feet.cell(body).asLong())) {
            approaches++;
            com.strata.StrataMod.LOG.info("[strata-crystal] target={} attempt={} range={} from={}",
                    target.getUUID(),approaches,range,body.blockPosition());
            tried.add(Feet.cell(body).asLong());
            var goal = new Stand(target.position(), target.getBoundingBox(), Snapshots.stats(body),
                    range, body.entityInteractionRange(), LongSet.of(tried.toLongArray()));
            trip = route(goal, target.blockPosition());
        }
        if (trip != null) {
            Trip.Status result = trip.tick();
            if (result == Trip.Status.RUNNING) {
                return BodyAction.progress("Moving to a crystal attack position");
            }
            stopTrip();
            if (result == Trip.Status.ARRIVED) {
                return BodyAction.progress("Checking the new line of fire");
            }
        }
        // Only remove a real obstruction after running out of alternate angles.
        BlockHitResult hit = ray(body.level(), body.getEyePosition(), target.getBoundingBox().getCenter());
        if (hit.getType() != HitResult.Type.BLOCK || range == 0) {
            return BodyAction.missed(range == 0 ? "No covered melee position. Bring a bow and arrows."
                    : "No safe shot at this crystal.");
        }
        obstacle = hit.getBlockPos();
        return clearObstruction();
    }

    private BodyAction shoot(int slot, RangedWeapon weapon, ItemStack stack, Aim aim) {
        if (shot == null) {
            body.hotbar().hold(slot);
            drawing = body.getMainHandItem();
            if (!ItemStack.isSameItemSameComponents(drawing, stack)) {
                return BodyAction.serverRefused("Could not hold the ranged weapon.");
            }
            shot = weapon.begin(body, drawing);
        }
        body.look().at(aim.lookPoint());
        if (shot.tick(aim, target)) {
            boolean fired = shot.fired();
            shot = null;
            drawing = null;
            if (!fired) {
                return BodyAction.serverRefused(weapon.misfireText());
            }
            impactAt = body.level().getGameTime() + (long) Math.ceil(aim.travelTicks()) + 3;
        }
        return BodyAction.progress("Shooting at the crystal");
    }

    private BodyAction clearObstruction() {
        var level = body.level();
        var state = level.getBlockState(obstacle);
        if (state.isAir()) {
            cleared();
            return BodyAction.progress("Rechecking the crystal");
        }
        if (state.hasBlockEntity() || obstacle.equals(body.getOnPos())
                || PlacedBlocks.of(level).isBuilt(obstacle.asLong())
                || DigRules.check(new LiveWorld(level), Snapshots.of(body), obstacle, state) != null
                || UnstableEdits.releasesGravityBlock(level, obstacle, Blocks.AIR.defaultBlockState())) {
            return BodyAction.missed("Cannot safely clear the obstruction at " + obstacle.toShortString());
        }
        Verdict permit = Permission.judge(body, Action.breakBlock(obstacle, state));
        if (!permit.allowed()) {
            return permit.kind() == Verdict.Kind.ASK ? BodyAction.needsConsent(permit.reason())
                    : BodyAction.denied(permit.reason());
        }
        if (body.look().point(obstacle) == null) {
            if (trip == null) {
                trip = route(Goals.use(level, Snapshots.stats(body), obstacle), obstacle);
            }
            Trip.Status status = trip.tick();
            if (status != Trip.Status.RUNNING) {
                stopTrip();
                if (status == Trip.Status.FAILED || body.look().point(obstacle) == null) {
                    return BodyAction.missed("Cannot reach the crystal's obstruction.");
                }
            }
            return BodyAction.progress("Approaching the obstruction");
        }
        stopTrip();
        return switch (digger.digStep(obstacle, ignored -> false, ignored -> {})) {
            case BROKE_TARGET, BROKE_OCCLUDER -> {
                cleared();
                yield BodyAction.progress("Cleared the obstruction");
            }
            case PROGRESSING -> BodyAction.progress("Clearing the obstruction");
            case REFUSED -> BodyAction.denied(digger.refusal().reason());
            case NO_SHOT -> BodyAction.missed("Lost sight of the obstruction.");
        };
    }

    private int groundAttempts;

    private Trip route(Goal goal, BlockPos toward) {
        // When carrying a ranged weapon, prefer walkable ground sightlines before editing/pillaring.
        boolean ranged = lastWeapon >= 0 && groundAttempts < 3;
        if (ranged) {
            groundAttempts++;
            return Trip.to(body, goal, Walking.spec(body.level()).edit().changes(false).build(), toward);
        }
        return Trip.to(body, goal, Walking.spec(body.level()).edit().consent(false).build(), toward);
    }

    private void cleared() {
        stop();
        obstacle = null;
        tried.clear();
        approaches = 0;
        groundAttempts = 0;
    }

    void stop() {
        stopTrip();
        stopDrawing();
        digger.cancel();
    }

    private void stopDrawing() {
        if (shot != null) {
            if (body.getUseItem() == drawing) {
                shot.abort();
            }
            shot = null;
            drawing = null;
        }
    }

    private void stopTrip() {
        if (trip != null) {
            trip.stop();
            trip = null;
        }
    }

    private static BlockHitResult ray(BlockGetter level, Vec3 eye, Vec3 to) {
        return level.clip(new ClipContext(eye, to,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
    }

    /** Search frozen world views. Recheck ballistics and vanilla explosion exposure on arrival. */
    private record Stand(Vec3 center, AABB box, BodyStats body, double range, double reach, LongSet tried) implements Goal {
        @Override
        public boolean contains(int x, int y, int z, Stance stance) {
            if (tried.contains(BlockPos.asLong(x, y, z)) || !stance.grounded()) {
                return false;
            }
            Vec3 eye = body.eye(x, stance.feetY(), z);
            if (range == 0) {
                return Reach.reaches(eye, box, reach);
            }
            double distance = center.distanceTo(new Vec3(x + 0.5, stance.feetY(), z + 0.5));
            return distance > CrystalSafety.BLAST_RADIUS + 1 && eye.distanceTo(box.getCenter()) < range;
        }

        @Override
        public double arrival(WorldView level, int x, int y, int z, Stance stance) {
            Vec3 eye = body.eye(x, stance.feetY(), z);
            if (range == 0 && ray(level, eye, center).getType() == HitResult.Type.MISS) {
                return Double.POSITIVE_INFINITY;
            }
            return ray(level, eye, box.getCenter()).getType() == HitResult.Type.MISS
                    || ray(level, eye, box.getCenter().add(0, 0.8, 0)).getType() == HitResult.Type.MISS
                    ? 0 : Double.POSITIVE_INFINITY;
        }

        @Override
        public double estimate(int x, int y, int z, Kinematics.Pace pace) {
            double distance = Math.hypot(x + 0.5 - center.x, z + 0.5 - center.z);
            return Math.max(0, distance - Math.max(range, reach + 2)) * pace.sprint();
        }

        @Override public Anchor anchor(Vec3 from) { return new Anchor(center.x, center.z); }
        @Override public LongSet endCells() { return null; }
        @Override public Heights heights() { return null; }
    }
}
