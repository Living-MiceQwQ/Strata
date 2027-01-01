package com.strata.navigation;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.nav.*;
import com.dwinovo.numen.pathing.api.*;
import com.dwinovo.numen.pathing.search.*;
import com.dwinovo.numen.task.move.*;
import com.strata.StrataMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;

/** One read-only ground quote per flight candidate. Keep the original arrival goal for the final walk. */
public final class TravelPlanner {
    private Planning search;
    private final BlockPos start, end;
    private final double distance;
    private final int climb, legs;
    private int waits;
    private boolean flying;
    private long last;
    private int reserveWear, reserveRockets;

    private TravelPlanner(NumenPlayer b, BlockPos end, int climb, int legs, Goal goal) {
        this.start = Feet.cell(b);
        this.end = end;
        this.climb = climb;
        this.legs = legs;
        distance = Math.hypot(end.getX()-b.getX(), end.getZ()-b.getZ());
        search = CompanionPorts.navigator(b,CompanionPorts.dangers(b),ThrowawayBlocks.factory())
                .plan(PlanQuery.of(goal,Walking.spec(b.level())));
    }

    public static TravelPlanner begin(NumenPlayer b, MoveToTaskRecord r, Destination dest) {
        if (!r.sailing || !"strata.move.travel".equals(r.getToolName()) || r.travel!=Travel.WALK
                || !(r.arrival.to() instanceof Where.Column || r.arrival.to() instanceof Where.Cell c && c.block()==null)
                || !ready(b) || FlightControl.wings(b,10)==-2 || Snapshots.mobility(b).fireworks()<8) return null;
        BlockPos target = dest.toward();
        double dx=target.getX()-b.getX(), dz=target.getZ()-b.getZ();
        double length=Math.hypot(dx,dz);
        if (length-r.arrival.range() < 32) return null;
        var level=b.level();
        int height=b.getBlockY();
        BlockPos end=null;
        // Do not price unknown columns as air. Re-evaluate from the last known landing area.
        for (int i=0; i<=Math.ceil(length/8) && i<=128; i++) {
            double f=Math.min(1,i*8/length);
            BlockPos col=BlockPos.containing(b.getX()+dx*f,b.getY(),b.getZ()+dz*f);
            if (!level.getWorldBorder().isWithinBounds(col) || !level.hasChunksAt(col.offset(-16,0,-16),col.offset(16,0,16))) break;
            int y=level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,col.getX(),col.getZ());
            if (y>=level.getMaxY()-20 || i==0 && y>b.getY()+4) return null;
            height=Math.max(height,y);
            if (y>level.getMinY()) end=new BlockPos(col.getX(),y,col.getZ());
        }
        if (end==null) return null;
        double span=Math.hypot(end.getX()-b.getX(),end.getZ()-b.getZ());
        if (span<32) return null;
        boolean full = end.getX()==target.getX() && end.getZ()==target.getZ();
        if (full && r.arrival.to() instanceof Where.Cell && Math.abs(end.getY()-target.getY())>8) return null;
        // Reserve for the whole projected return journey even if only a short corridor is loaded.
        int legs=full ? 1 : Math.max(2,(int)Math.ceil(length/span));
        return new TravelPlanner(b,end,height-b.getBlockY()+16,legs,full ? dest.goal() : Goals.at(end));
    }

    private static boolean ready(NumenPlayer b) {
        return b.onGround() && !b.isPassenger() && !b.isInWater() && !b.isOnFire() && !b.isUsingItem()
                && !b.isCreative() && !b.isSpectator() && b.hurtTime==0 && b.containerMenu==b.inventoryMenu;
    }

    private static boolean safeFuel(NumenPlayer b) {
        var off=b.getOffhandItem();
        return (!off.is(Items.FIREWORK_ROCKET) || FlightControl.safeRocket(off))
                && b.getInventory().getNonEquipmentItems().stream().noneMatch(
                        item -> item.is(Items.FIREWORK_ROCKET) && !FlightControl.safeRocket(item));
    }

    public boolean pending() { return search!=null; }
    public boolean flying() { return flying; }

    public Trip poll(NumenPlayer b) {
        if (!ready(b) || !start.equals(Feet.cell(b)) || ++waits>35) {
            cancel(b);
            return null;
        }
        var result=search.poll();
        if (result==null) return null;
        search=null;
        double ground=result.route()==null ? distance*3.56 :
                result.route().legs().stream().mapToDouble(Route.Leg::ticks).sum();
        double boat=SurfaceCrossing.boatTicks(b,end);
        ground=Math.min(ground,boat);
        boolean blocked=result.outcome() instanceof com.dwinovo.numen.pathing.api.Outcome.NoRoute
                && result.partial()==null && !Double.isFinite(boat);
        var fuel=Snapshots.mobility(b);
        var cost=FlightBudget.estimate(distance,climb,fuel.rocketBurn(),false);
        if ((!blocked && !cost.worthwhile(ground)) || !safeFuel(b)
                || cost.requiredWear(legs)>Integer.MAX_VALUE) return null;
        int required=(int)cost.requiredWear(legs);
        int slot=FlightControl.wings(b,required);
        if (slot==-2) return null;
        var wing=slot==-1 ? b.getItemBySlot(EquipmentSlot.CHEST) : b.getInventory().getItem(slot);
        if (!cost.supplied(FlightControl.life(wing),fuel.fireworks(),legs)) return null;
        var control=FlightControl.of(b);
        if (!control.equip(b,required)) { control.finish(b); return null; }
        var goal=Destination.of(b,Arrival.to(new Where.Column(end.getX(),end.getZ()),null),start).goal();
        var admission=Trip.admit(b,Travel.GLIDE,goal);
        StrataMod.LOG.info("[strata-travel] body={} leg={} ground={} estimate={} lack={}",
                b.getScoreboardName(),end,ground,cost,admission.lack());
        if (admission.lack()!=null) { control.finish(b); return null; }
        reserveWear=required-cost.wear();
        reserveRockets=(int)cost.requiredRockets(legs)-cost.rockets();
        flying=true;
        last=b.level().getGameTime();
        control.cruise(b);
        return Trip.to(b,goal,Walking.spec(b.level()),end).travelling(Travel.GLIDE,admission);
    }

    public boolean continueFlight(NumenPlayer b) {
        long now=b.level().getGameTime();
        if (now-last>1 || !safeFuel(b) || FlightControl.life(b.getItemBySlot(EquipmentSlot.CHEST))<=reserveWear
                || Snapshots.mobility(b).fireworks()<=reserveRockets) return false;
        last=now;
        FlightControl.of(b).cruise(b);
        return true;
    }

    public void cancel(NumenPlayer b) {
        if (search!=null) search.cancel();
        search=null;
        if (flying) FlightControl.of(b).finish(b);
        flying=false;
    }
}
