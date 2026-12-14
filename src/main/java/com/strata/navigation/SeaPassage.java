package com.strata.navigation;

import com.dwinovo.numen.FailureType;
import com.dwinovo.numen.act.BlockDigger;
import com.dwinovo.numen.api.entity.Controls;
import com.dwinovo.numen.api.entity.Mouse;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.dwinovo.numen.pathing.api.Snapshots;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Executes a planned sea entrance through the companion's normal movement and mouse inputs. */
public final class SeaPassage {
    public enum Result { RUNNING, DONE, FAILED }

    private enum Phase { APPROACH, PLACE_DOOR, REFILL, DIG, RECOVER_DOOR, ENTER, SEAL, DRAIN }

    private static final double ARRIVAL = 0.17;
    private static final double EPSILON = 0.001;
    private static final int FINISH_DIVE = 85;

    private final SeaPlanner.Route route;
    private final Level level;
    private final DoorSupport door;
    private final BlockPos floor;
    private final Vec3 towardShaft;
    private final Consumer<BlockDigger.Broken> breaks;
    private final List<BlockPos> placed = new ArrayList<>(3);
    private Phase phase = Phase.APPROACH;
    private long deadline;
    private double closest = Double.POSITIVE_INFINITY;
    private int next;
    private int dug;
    private BlockState doorBeforeRecovery;
    private String reason;
    private FailureType failure = FailureType.NO_PATH;

    public SeaPassage(NumenPlayer body, SeaPlanner.Route route, Consumer<BlockDigger.Broken> breaks) {
        this.route = route;
        this.level = body.level();
        this.breaks = breaks;
        door = new DoorSupport(route.door());
        floor = route.shaft().below(2);
        towardShaft = Vec3.atBottomCenterOf(route.shaft().above()).subtract(Vec3.atBottomCenterOf(route.door()));
        deadline = level.getGameTime() + 40;
    }

    public Result tick(NumenPlayer body) {
        if (body.level() != level || body.isInLava()) return fail(body, "the seafloor entrance is no longer safe");
        body.controls().releaseAll();
        return switch (phase) {
            case APPROACH -> approach(body);
            case PLACE_DOOR -> placeDoor(body);
            case REFILL -> refill(body);
            case DIG -> dig(body);
            case RECOVER_DOOR -> recoverDoor(body);
            case ENTER -> enter(body);
            case SEAL -> seal(body);
            case DRAIN -> drain(body);
        };
    }

    private Result approach(NumenPlayer body) {
        List<Vec3> points = route.approach();
        while (next < points.size() && near(body, points.get(next))) {
            next++;
            closest = Double.POSITIVE_INFINITY;
        }
        Vec3 center = Vec3.atBottomCenterOf(route.door());
        Vec3 target = next < points.size() ? points.get(next) : center;
        if (next == points.size() && near(body, center)) return begin(Phase.PLACE_DOOR, 12);
        if (next == 0 && !body.isEyeInFluid(FluidTags.WATER) && body.getAirSupply() < body.getMaxAirSupply()) {
            if (body.isInWater()) body.controls().press(Controls.Key.JUMP);
            return expired() ? fail(body, "I could not refill before diving") : Result.RUNNING;
        }
        double remaining = body.position().distanceTo(target);
        for (int i = next + 1; i < points.size(); i++) remaining += points.get(i - 1).distanceTo(points.get(i));
        if (!PlannedWater.reserve(body, remaining * Snapshots.swimTicksPerBlock(body) + 24)) {
            return fail(body, "there is not enough air to reach the door shelter");
        }
        double distance = body.position().distanceTo(target);
        if (distance + 0.035 < closest) {
            closest = distance;
            deadline = level.getGameTime() + 32;
        }
        if (expired() || !clear(body, target)) return fail(body, "the dive to the door shelter is blocked");
        steer(body, target);
        return Result.RUNNING;
    }

    private Result placeDoor(NumenPlayer body) {
        if (expired() || !PlannedWater.reserve(body, 16) || !SeaPlanner.intact(body, route, 0)) {
            return fail(body, "the door site changed or is out of safe diving range");
        }
        if (!DoorSupport.hasDoor(body)) return fail(body, "I no longer have a breathing door", FailureType.NO_MATERIAL);
        if (!DoorSupport.canPlace(body, route.door())) {
            return fail(body, "the door cannot be placed at the planned site", FailureType.REFUSED);
        }
        Vec3 hit = Vec3.atBottomCenterOf(route.door()).add(towardShaft.scale(0.44)).add(0, -0.01, 0);
        return switch (door.place(body, hit)) {
            case RUNNING -> Result.RUNNING;
            case FAILED -> fail(body, "I could not place the breathing door");
            case DONE -> {
                placed.add(route.door());
                placed.add(route.door().above());
                yield begin(Phase.REFILL, 105);
            }
        };
    }

    private Vec3 digStand() {
        // Keep the eyes inside the pocket and close enough to see the bottom through the shaft opening.
        return Vec3.atBottomCenterOf(route.door()).add(towardShaft.scale(SeaPlanner.DIG_OFFSET));
    }

    private boolean breathingInside(NumenPlayer body) {
        BlockPos eye = BlockPos.containing(body.getEyePosition());
        return door.intact(body) && (eye.equals(route.door()) || eye.equals(route.door().above()))
                && !body.isEyeInFluid(FluidTags.WATER);
    }

    private Result refill(NumenPlayer body) {
        if (expired() || !door.intact(body) || !PlannedWater.reserve(body, 12)) {
            return fail(body, "I could not breathe inside the door shelter");
        }
        Vec3 stand = digStand();
        if (stand.subtract(body.position()).horizontalDistance() > 0.07 || !body.onGround() || !breathingInside(body)) {
            if (!clear(body, stand)) return fail(body, "the door panel blocks the breathing position");
            if (body.onGround()) {
                body.look().faceToward(stand.x, stand.z);
                body.controls().press(Controls.Key.SNEAK);
                body.controls().press(Controls.Key.FORWARD);
            } else {
                steer(body, stand);
            }
            return Result.RUNNING;
        }
        if (body.getAirSupply() < body.getMaxAirSupply()) return Result.RUNNING;
        return begin(Phase.DIG, 0);
    }

    private Result dig(NumenPlayer body) {
        if (!breathingInside(body)) return fail(body, "I lost the breathing position during excavation");
        if (!SeaPlanner.intact(body, route, dug)) return fail(body, "the seafloor walls changed during excavation");
        BlockPos block = route.shaft().below(dug);
        BlockState state = level.getBlockState(block);
        if (!Permission.judge(body, Action.breakBlock(block, state)).allowed()) {
            return fail(body, "excavation was refused at " + block.toShortString(), FailureType.REFUSED);
        }
        if (deadline == 0) {
            var tool = DoorSupport.bestTool(body, state);
            if (tool.ticks() == Integer.MAX_VALUE) return fail(body, "the seafloor block cannot be dug");
            body.hotbar().hold(tool.slot());
            deadline = level.getGameTime() + tool.ticks() + 24;
        }
        if (expired()) return fail(body, "excavation stalled at " + block.toShortString());
        if (!aimAtTop(body, block)) return fail(body, "the door shelter has no clear mining angle to " + block.toShortString());
        return switch (body.mouse().dig()) {
            case Mouse.Strike.Broke broke -> {
                breaks.accept(new BlockDigger.Broken(broke.pos(), broke.before()));
                body.mouse().release();
                deadline = 0;
                yield ++dug == 3 ? begin(Phase.RECOVER_DOOR, 0) : Result.RUNNING;
            }
            case Mouse.Strike.Refused refused -> fail(body, "excavation was refused at " + block.toShortString(), FailureType.REFUSED);
            case Mouse.Strike.Missed missed -> fail(body, "I lost sight of the seafloor block");
            case Mouse.Strike.Swinging swinging -> Result.RUNNING;
        };
    }

    private boolean aimAtTop(NumenPlayer body, BlockPos block) {
        for (double offset : new double[]{0.38, 0.48, 0.20, 0.0}) {
            body.look().at(Vec3.atBottomCenterOf(block.above()).add(towardShaft.scale(offset)).add(0, -EPSILON, 0));
            if (body.mouse().on(block) != null) return true;
        }
        return false;
    }

    private Result recoverDoor(NumenPlayer body) {
        if (!SeaPlanner.intact(body, route, 3) || !PlannedWater.reserve(body, FINISH_DIVE)) {
            return fail(body, "the excavated shaft cannot be entered and sealed within the air supply");
        }
        if (deadline == 0) {
            doorBeforeRecovery = level.getBlockState(route.door());
            int mining = DoorSupport.bestTool(body, doorBeforeRecovery).ticks();
            if (mining == Integer.MAX_VALUE) return fail(body, "the placed door cannot be recovered");
            deadline = level.getGameTime() + mining + 50L;
        }
        if (expired()) return fail(body, "I could not recover the door in time");
        boolean intact = door.intact(body);
        DoorSupport.Result recovered = door.recover(body);
        if (intact && !door.intact(body)) breaks.accept(new BlockDigger.Broken(route.door(), doorBeforeRecovery));
        return switch (recovered) {
            case RUNNING -> Result.RUNNING;
            case FAILED -> fail(body, "I could not recover the breathing door");
            case DONE -> begin(Phase.ENTER, 55);
        };
    }

    private Result enter(NumenPlayer body) {
        if (expired() || !PlannedWater.reserve(body, 30) || !SeaPlanner.intact(body, route, 3)) {
            return fail(body, "I could not enter the excavated shaft safely");
        }
        Vec3 center = Vec3.atBottomCenterOf(floor);
        Vec3 mouth = Vec3.atBottomCenterOf(route.shaft().above());
        if (near(body, center) && body.getBoundingBox().maxY < route.shaft().getY()) return begin(Phase.SEAL, 12);
        if (next == 0 && body.position().subtract(mouth).horizontalDistance() < ARRIVAL) next++;
        Vec3 target = next == 0 ? mouth : center;
        if (!clear(body, target)) return fail(body, "the way into the shaft is blocked");
        steer(body, target);
        return Result.RUNNING;
    }

    private Result seal(NumenPlayer body) {
        BlockPos shaft = route.shaft();
        if (expired() || !PlannedWater.reserve(body, 20) || !SeaPlanner.intact(body, route, 3)
                || body.getBoundingBox().maxY >= shaft.getY()) return fail(body, "the shaft cannot be sealed safely");
        BlockState before = level.getBlockState(shaft);
        if (!before.isAir() && !before.is(Blocks.WATER)) return fail(body, "the top of the shaft is obstructed");
        if (!Permission.judge(body, Action.place(shaft, before, route.seal().asItem())).allowed()) {
            return fail(body, "placing the shaft seal was refused", FailureType.REFUSED);
        }
        if (body.getInventory().countItem(route.seal().asItem()) == 0
                || !body.hotbar().grip(route.seal().asItem()).ready()) {
            return fail(body, "I no longer have the block for the shaft seal", FailureType.NO_MATERIAL);
        }
        if (!aimSeal(body)) return fail(body, "the top of the shaft has no reachable support face");
        boolean shift = body.isShiftKeyDown();
        body.setShiftKeyDown(true);
        Mouse.Use use;
        try {
            use = body.mouse().usePath();
        } finally {
            body.setShiftKeyDown(shift);
        }
        if (use instanceof Mouse.Use.Waiting) return Result.RUNNING;
        if (use instanceof Mouse.Use.Refused) return fail(body, "placing the shaft seal was refused", FailureType.REFUSED);
        if (!level.getBlockState(shaft).is(route.seal())) return fail(body, "the seal did not land in the shaft opening");
        placed.add(shaft);
        return begin(Phase.DRAIN, 85);
    }

    private boolean aimSeal(NumenPlayer body) {
        BlockPos shaft = route.shaft();
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos support = shaft.relative(side);
            BlockState state = level.getBlockState(support);
            if (!state.isFaceSturdy(level, support, side.getOpposite())
                    || !Permission.judge(body, Action.useBlock(support, state)).allowed()) continue;
            body.look().at(Vec3.atCenterOf(shaft).add(side.getStepX() * 0.501, 0, side.getStepZ() * 0.501));
            var hit = body.mouse().on(support);
            if (hit != null && hit.getDirection() == side.getOpposite()) return true;
        }
        return false;
    }

    private Result drain(NumenPlayer body) {
        BlockPos shaft = route.shaft();
        if (expired() || !PlannedWater.reserve(body, 12) || !level.getBlockState(shaft).is(route.seal())) {
            return fail(body, "the sealed shaft did not become breathable");
        }
        if (!level.getFluidState(floor).isEmpty() || !level.getFluidState(floor.above()).isEmpty()
                || !body.onGround() || body.isEyeInFluid(FluidTags.WATER)
                || !floor.equals(body.blockPosition()) || body.getAirSupply() < body.getMaxAirSupply()) return Result.RUNNING;
        stop(body);
        return Result.DONE;
    }

    private boolean clear(NumenPlayer body, Vec3 target) {
        var box = body.getBoundingBox().expandTowards(target.subtract(body.position())).deflate(EPSILON);
        BlockPos first = BlockPos.containing(box.minX, box.minY, box.minZ);
        BlockPos last = BlockPos.containing(box.maxX, box.maxY, box.maxZ);
        for (BlockPos cell : BlockPos.betweenClosed(first, last)) {
            if (!level.hasChunkAt(cell) || !level.getWorldBorder().isWithinBounds(cell)
                    || level.getFluidState(cell).is(FluidTags.LAVA)
                    || level.getBlockState(cell).is(Blocks.BUBBLE_COLUMN)) return false;
        }
        return !level.getBlockCollisions(body, box).iterator().hasNext();
    }

    private static boolean near(NumenPlayer body, Vec3 point) {
        Vec3 error = point.subtract(body.position());
        return Math.abs(error.y) <= ARRIVAL && error.horizontalDistance() <= ARRIVAL;
    }

    private static void steer(NumenPlayer body, Vec3 point) {
        Vec3 error = point.subtract(body.position());
        if (error.horizontalDistance() > 0.08) {
            body.look().faceToward(point.x, point.z);
            body.controls().press(Controls.Key.FORWARD);
        }
        body.controls().set(Controls.Key.JUMP, error.y > 0.12 && body.isInWater());
        body.controls().set(Controls.Key.SNEAK, error.y < -0.08 && body.isInWater());
    }

    private boolean expired() {
        return level.getGameTime() > deadline;
    }

    private Result begin(Phase step, int ticks) {
        phase = step;
        deadline = ticks == 0 ? 0 : level.getGameTime() + ticks;
        next = 0;
        return Result.RUNNING;
    }

    private Result fail(NumenPlayer body, String why) {
        return fail(body, why, FailureType.NO_PATH);
    }

    private Result fail(NumenPlayer body, String why, FailureType problem) {
        stop(body);
        reason = why;
        failure = problem;
        return Result.FAILED;
    }

    public void stop(NumenPlayer body) {
        body.mouse().release();
        body.controls().releaseAll();
        PlannedWater.clear(body);
    }

    public String reason() { return reason; }
    public FailureType failure() { return failure; }
    public List<BlockPos> placed() { return List.copyOf(placed); }
}
