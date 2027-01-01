package com.strata.navigation;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.dwinovo.numen.nav.BoatNav;
import com.dwinovo.numen.task.move.MoveToTaskRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/** One optional leg of a walk. Only board the plain boat placed by this walk. */
public final class SurfaceCrossing {
    private record Channel(BlockPos launch, BlockPos shore) {}
    private final AbstractBoat boat;
    private final BoatNav pilot;
    private final BlockPos shore;
    private int boardingTicks;

    private SurfaceCrossing(NumenPlayer body, AbstractBoat boat, BoatNav.Chart chart, BlockPos shore) {
        this.boat = boat;
        this.pilot = new BoatNav(body, chart);
        this.shore = shore;
    }

    private static boolean landing(ServerLevel level, BlockPos feet) {
        if (!level.hasChunkAt(feet) || !level.getWorldBorder().isWithinBounds(feet)) return false;
        var floor = level.getBlockState(feet.below());
        return floor.isFaceSturdy(level, feet.below(), Direction.UP) && !floor.is(Blocks.MAGMA_BLOCK)
                && !floor.is(Blocks.CAMPFIRE) && !floor.is(Blocks.SOUL_CAMPFIRE) && !floor.is(Blocks.CACTUS)
                && level.isEmptyBlock(feet) && level.isEmptyBlock(feet.above());
    }

    // Check both shores and the whole corridor in loaded terrain before spending a boat.
    private static Channel channel(ServerLevel level, BlockPos start, BlockPos end) {
        int dx = end.getX() - start.getX(), dz = end.getZ() - start.getZ();
        int steps = Math.max(Math.abs(dx), Math.abs(dz));
        if (steps < 14 || Math.abs(end.getY() - start.getY()) > 8) return null;
        BlockPos launch = null, previous = null;
        for (int i = 1; i <= Math.min(steps, 48); i++) {
            var feet = start.offset((int)Math.round(i * (double)dx / steps), 0, (int)Math.round(i * (double)dz / steps));
            if (!level.hasChunkAt(feet) || !level.getWorldBorder().isWithinBounds(feet)) return null;
            if (!level.getBlockState(feet.below()).is(Blocks.WATER)) {
                if (!landing(level, feet)) return null;
                if (launch != null) return feet.distSqr(launch) >= 144 ? new Channel(launch,feet) : null;
                if (i >= 2) return null;
                continue;
            }
            if (!level.isEmptyBlock(feet) || !level.isEmptyBlock(feet.above())) return null;
            if (previous != null) {
                if (launch == null) launch = feet.below();
                else if (RouteAdvice.surface(level,previous) == null) return null;
            }
            previous = feet;
        }
        return null;
    }

    static double boatTicks(NumenPlayer body, BlockPos target) {
        if (body.getInventory().getNonEquipmentItems().stream().noneMatch(s ->
                s.is(ItemTags.BOATS) && !s.is(ItemTags.CHEST_BOATS))) return Double.POSITIVE_INFINITY;
        var ch = channel(body.level(), body.blockPosition(), target);
        if (ch == null) return Double.POSITIVE_INFINITY;
        return 24 + Math.sqrt(ch.launch.distSqr(ch.shore))*2.6 + Math.sqrt(ch.shore.distSqr(target))*4;
    }

    public static SurfaceCrossing begin(NumenPlayer body, MoveToTaskRecord record, BlockPos target) {
        if (body.isPassenger() || !body.onGround() || body.isInWater() || body.isOnFire() || body.hurtTime > 0
                || body.isUsingItem() || body.containerMenu != body.inventoryMenu || body.isCreative()) return null;
        var level = body.level();
        var route = channel(level,body.blockPosition(),target);
        if (route == null) return null;
        var stack = body.getInventory().getNonEquipmentItems().stream()
                .filter(s -> s.is(ItemTags.BOATS) && !s.is(ItemTags.CHEST_BOATS)).findFirst().orElse(null);
        if (stack == null) {
            RouteAdvice.of(body).shore(body,record,target);
            return null;
        }
        var water = route.launch();
        var area = new AABB(water).inflate(1);
        var state = level.getBlockState(water);
        if (!level.mayInteract(body,water) || !Permission.judge(body,Action.useBlock(water,state)).allowed()
                || !Permission.judge(body,Action.place(water,state,stack.getItem())).allowed()
                || !level.getEntitiesOfClass(AbstractBoat.class,area).isEmpty()) return null;
        var chart = BoatNav.chart(body,water,route.shore());
        if (chart.why() != null || chart.end() == null || chart.end().distSqr(route.shore()) > 9) return null;
        body.look().at(Vec3.atCenterOf(water).add(0,0.35,0));
        if (body.mouse().itemRayOn(ClipContext.Fluid.SOURCE_ONLY,water) == null) return null;
        var item = stack.getItem();
        var grip = body.hotbar().grip(item);
        if (!grip.ready()) return null;
        var held = body.getItemInHand(grip.hand());
        if (!held.is(item) || !body.gameMode.useItem(body,level,held,grip.hand()).consumesAction()) return null;
        RouteAdvice.deployed(body,record,water,route.shore());
        var added = level.getEntitiesOfClass(AbstractBoat.class,area);
        return added.size() == 1 ? new SurfaceCrossing(body,added.getFirst(),chart,route.shore()) : null;
    }

    public BoatNav.Status tick(NumenPlayer body) {
        if (body.getVehicle() != boat) {
            if (++boardingTicks > 10 || body.isPassenger() || !boat.isAlive() || boat.isVehicle()
                    || !Permission.judge(body,Action.useEntity(boat)).allowed()) return BoatNav.Status.FAILED;
            body.look().at(boat.getBoundingBox().getCenter());
            if (body.mouse().pick() instanceof EntityHitResult hit && hit.getEntity() == boat) body.mouse().use(false);
            return BoatNav.Status.RUNNING;
        }
        boardingTicks = 10;
        var status = pilot.tick();
        if (status != BoatNav.Status.ARRIVED) return status;
        if (!landing(body.level(),shore) || shore.distToCenterSqr(boat.position()) > 25) return BoatNav.Status.FAILED;
        body.stopRiding();
        return BoatNav.Status.ARRIVED;
    }

    public boolean progressing() { return pilot.progressing(); }
    public void stop() { pilot.stop(); }
}
