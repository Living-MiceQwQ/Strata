package com.strata.survival;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.strata.StrataMod;
import com.strata.navigation.FlightControl;
import com.strata.tactics.CombatEngagement;
import com.strata.tactics.TacticalSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Local emergency controls. Prediction is read-only. Only the selected MLG task calls execute. */
public final class AirRescue {
    public enum Danger { VOID, LAVA, FLOOR, WALL, UNKNOWN, WATER }
    public record Impact(Danger danger, int ticks, Vec3 feet, float damage) {}
    private enum Action { NONE, WINGS, PEARL, DRINK }
    private Action action=Action.NONE;
    private Level level;
    private Vec3 lastSafe, landing;
    private LavaPearl shot;
    private long pearlUntil, boostAt, scanAt;
    private boolean thrown, flying, combat, avoidingLava;
    private int refusals;
    private final List<Vec3> pads=new ArrayList<>();
    private Impact impact;

    public static AirRescue of(NumenPlayer b) {
        return b.state(AirRescue.class,AirRescue::new);
    }

    public void remember(NumenPlayer b) {
        if (level!=b.level() || !b.isAlive()) {
            level=b.level();
            lastSafe=null;
            reset();
            pearlUntil=boostAt=0;
        }
        if (b.onGround() && !b.isOnFire() && !b.isInLava() && b.isAlive()
                && b.level().getBlockState(b.getOnPos()).isFaceSturdy(b.level(),b.getOnPos(),Direction.UP))
            lastSafe=Vec3.atBottomCenterOf(b.getOnPos().above());
    }

    public static boolean pearlWillSave(NumenPlayer b, Impact hit) {
        return LavaPearl.returning(b, hit.danger==Danger.VOID ? 22 : hit.ticks-1);
    }

    public boolean awaitingPearl(NumenPlayer b) {
        return b.level()==level && b.level().getGameTime()<pearlUntil
                && b.getEnderPearls().stream().anyMatch(p->p.isAlive() && p.level()==b.level());
    }

    public void reset() {
        action=Action.NONE;
        pads.clear();
        landing=null;
        scanAt=0;
        shot=null;
        flying=thrown=avoidingLava=false;
        refusals=0;
    }

    public boolean active() { return flying || thrown || refusals>0 || action==Action.DRINK; }

    private static boolean clear(NumenPlayer b, Vec3 from, Vec3 to) {
        if (!b.level().hasChunksAt(BlockPos.containing(from),BlockPos.containing(to))) return false;
        return b.level().clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,
                ClipContext.Fluid.ANY,b)).getType()==HitResult.Type.MISS;
    }

    private void findPads(NumenPlayer b, LavaTerrain terrain) {
        long now=b.level().getGameTime();
        if (now<scanAt) return;
        scanAt=now+5;
        pads.clear();
        if (lastSafe!=null && lastSafe.distanceToSqr(b.position())<96*96
                && b.level().hasChunkAt(BlockPos.containing(lastSafe)) && terrain.safeLanding(lastSafe,.1,.04))
            pads.add(lastSafe);
        if (impact.danger==Danger.FLOOR && terrain.safeLanding(impact.feet,.15,.04)) pads.add(impact.feet);
        int top=Math.min(b.level().getMaxY()-2,b.getBlockY()+10);
        int bottom=Math.max(b.level().getMinY(),b.getBlockY()-48);
        for (int r : new int[]{2,5,9,14,22,32}) {
            for (int j=0; j<12; j++) {
                double a=j*Math.PI/6;
                var pos=BlockPos.containing(b.getX()+Math.cos(a)*r,top,b.getZ()+Math.sin(a)*r);
                if (!b.level().hasChunkAt(pos)) continue;
                for (int y=top; y>=bottom; y--) {
                    var floor=pos.atY(y);
                    var state=b.level().getBlockState(floor);
                    if (state.isAir()) continue;
                    if (!state.getFluidState().isEmpty()) break;
                    if (!state.isFaceSturdy(b.level(),floor,Direction.UP)) continue;
                    var pad=Vec3.atBottomCenterOf(floor.above());
                    if (terrain.safeLanding(pad,.1,.04)) { pads.add(pad); break; }
                }
            }
        }
        // Lava may spread over a dry bank before touchdown. Prefer a setback, retaining
        // the nearest dry cell only when no safer platform is available.
        pads.sort(Comparator.comparingDouble(p -> p.distanceToSqr(b.position())));
        if (avoidingLava) {
            List<Vec3> inland=new ArrayList<>();
            for (var pad:pads) {
                if (!exposedBank(b,pad)) inland.add(pad);
                if (inland.size()==16) break;
            }
            if (!inland.isEmpty()) {
                pads.clear();
                pads.addAll(inland);
            }
        }
        if (pads.size()>16) pads.subList(16,pads.size()).clear();
    }

    private static boolean exposedBank(NumenPlayer b, Vec3 pad) {
        var level=b.level();
        BlockPos center=BlockPos.containing(pad);
        int radius=level.dimension()==Level.NETHER ? 8 : 4; // spread plus a block for landing error
        for (var pos:BlockPos.betweenClosed(center.offset(-radius,0,-radius),center.offset(radius,1,radius))) {
            if (Math.abs(pos.getX()-center.getX())+Math.abs(pos.getZ()-center.getZ())>radius) continue;
            if (!level.hasChunkAt(pos) || level.getFluidState(pos).is(net.minecraft.tags.FluidTags.LAVA)) return true;
        }
        return false;
    }

    private static boolean fuel(NumenPlayer b) {
        return FlightControl.safeRocket(b.getOffhandItem())
                || b.getInventory().getNonEquipmentItems().stream().anyMatch(FlightControl::safeRocket);
    }

    private static boolean mayThrow(NumenPlayer b, boolean combat) {
        int n=b.getInventory().countItem(Items.ENDER_PEARL);
        return n>0 && (!combat || TacticalSettings.maySpendTacticalPearl(n))
                && !b.getCooldowns().isOnCooldown(Items.ENDER_PEARL.getDefaultInstance());
    }

    public boolean plan(NumenPlayer b, Impact hit, boolean fighting, boolean cushion) {
        if (level!=b.level()) remember(b);
        impact=hit;
        combat=fighting;
        if (awaitingPearl(b)) return true;
        action=Action.NONE;
        if (hit.danger==Danger.WATER && !flying) return false;
        boolean abyss=hit.danger==Danger.VOID;
        boolean lava=hit.danger==Danger.LAVA;
        int wing=FlightControl.wings(b,1);
        boolean canFly=refusals<3 && (b.isFallFlying() || wing!=-2 && hit.ticks>=(wing==-1 ? 2 : 3));
        boolean pearl=!thrown && b.getEnderPearls().isEmpty() && mayThrow(b,fighting);
        if (!canFly && !pearl && !lava) return false;
        var terrain=new LavaTerrain(b);
        if (lava && !avoidingLava) { avoidingLava=true; scanAt=0; }
        findPads(b,terrain);
        if (landing==null || !terrain.safeLanding(landing,.15,.03)
                || avoidingLava && exposedBank(b,landing))
            landing=pads.stream().filter(p->clear(b,b.getEyePosition(),p.add(0,1,0))
                    || clear(b,b.getEyePosition(),p.add(0,6,0))).findFirst().orElse(null);
        boolean downward=landing!=null && b.getY()-landing.y > 2+landing.subtract(b.position()).horizontalDistance()/6;
        boolean rocket=fuel(b);
        boolean room=clear(b,b.getEyePosition(),b.getEyePosition().add(0,4,0));
        boolean steer=canFly && (downward || rocket && room && (abyss || landing!=null || lava));
        if (!steer && pearl && hit.ticks>1) {
            shot=LavaPearl.rescue(b,terrain,pads,abyss ? 22 : hit.ticks-1);
            if (shot==null && hit.ticks%5==0)
                StrataMod.LOG.debug("[strata-rescue] no safe pearl risk={} ticks={} pads={} motion={} launch={}",
                        hit.danger,hit.ticks,pads.size(),b.getDeltaMovement(),b.getKnownMovement());
            if (shot!=null) { action=Action.PEARL; return true; }
        }
        if (steer || canFly && (flying || b.isFallFlying() || !cushion && !abyss && landing!=null)) {
            action=Action.WINGS;
            return true;
        }
        if (lava && !fighting && (FireEscapeChain.fireResistancePotion(b.getUseItem())
                || b.getInventory().getNonEquipmentItems().stream().anyMatch(FireEscapeChain::fireResistancePotion))) {
            action=Action.DRINK;
            return true;
        }
        return false;
    }

    public boolean execute(NumenPlayer b) {
        if (awaitingPearl(b)) return true;
        if (action==Action.NONE) return false;
        CombatEngagement.cancelCharge(b);
        b.controls().stop();
        long now=b.level().getGameTime();
        if (action==Action.PEARL) {
            if (thrown || !mayThrow(b,combat)) return false;
            b.look().at(b.getEyePosition().add(shot.facing().scale(16)));
            var grip=b.hotbar().grip(Items.ENDER_PEARL);
            var held=b.getItemInHand(grip.hand());
            if (grip.ready() && held.is(Items.ENDER_PEARL) && mayThrow(b,combat)
                    && b.gameMode.useItem(b,b.level(),held,grip.hand()).consumesAction()) {
                thrown=true;
                pearlUntil=now+shot.ticks()+3;
                StrataMod.LOG.info("[strata-rescue] body={} pearl={} combat={}",b.getScoreboardName(),impact.danger,combat);
            }
            return true;
        }
        if (action==Action.DRINK) {
            if (FireEscapeChain.fireResistancePotion(b.getUseItem())) return true;
            var items=b.getInventory().getNonEquipmentItems();
            for (int i=0;i<items.size();i++) if (FireEscapeChain.fireResistancePotion(items.get(i))) {
                b.hotbar().hold(i);
                var held=b.getMainHandItem();
                if (FireEscapeChain.fireResistancePotion(held)) b.gameMode.useItem(b,b.level(),held,InteractionHand.MAIN_HAND);
                break;
            }
            return true;
        }
        if (!b.isFallFlying()) {
            boolean ok=FlightControl.of(b).equip(b,1) && b.controls().unfurl(b) && b.isFallFlying();
            StrataMod.LOG.info("[strata-rescue] body={} risk={} ticks={} combat={} open={} pad={}",
                    b.getScoreboardName(),impact.danger,impact.ticks,combat,ok,landing);
            if (!ok) { refusals++; return true; }
        }
        flying=true;
        fly(b,now);
        return true;
    }

    private void fly(NumenPlayer b,long now) {
        Vec3 offset=landing==null ? b.getLookAngle() : landing.subtract(b.position());
        double range=offset.horizontalDistance(), drop=-offset.y;
        boolean lift=landing==null || drop<range/6+2;
        if (landing!=null && drop>=-1 && drop<3 && range<6) lift=false;
        Vec3 forward=new Vec3(offset.x,0,offset.z).normalize();
        if (forward.lengthSqr()<.1) forward=Vec3.directionFromRotation(0,b.getYRot());
        double pitch=lift && fuel(b) ? -58 : drop<5 ? -12 : 12;
        if (!lift && drop>8 && range<10) {
            Vec3 tangent=new Vec3(-forward.z,0,forward.x);
            forward=tangent.add(forward.scale((range-6)*.25)).normalize();
        }
        Vec3 eye=b.getEyePosition();
        for (int angle:new int[]{0,30,-30,65,-65,100,-100,160}) {
            Vec3 heading=forward.yRot((float)Math.toRadians(angle));
            Vec3 ray=heading.add(0,-Math.tan(Math.toRadians(pitch)),0).normalize();
            if (!clear(b,eye,eye.add(ray.scale(lift?12:5)))) continue;
            b.look().at(eye.add(ray.scale(20)));
            if (lift && fuel(b) && now>=boostAt && b.getDeltaMovement().y<.35
                    && clear(b,eye,eye.add(b.getLookAngle().scale(12)))) {
                var grip=b.hotbar().grip(Items.FIREWORK_ROCKET);
                if (!grip.ready()) break;
                var held=b.getItemInHand(grip.hand());
                if (FlightControl.safeRocket(held) && b.isFallFlying()
                        && b.gameMode.useItem(b,b.level(),held,grip.hand()).consumesAction()) {
                    boostAt=now+12;
                    StrataMod.LOG.info("[strata-rescue] body={} boosted",b.getScoreboardName());
                }
            }
            return;
        }
        b.setXRot(-30);
    }
}
