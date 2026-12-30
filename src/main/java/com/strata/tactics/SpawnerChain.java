package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.level.block.Blocks;

public final class SpawnerChain implements Task {
    private BlockPos target;
    private long next, deadline;
    private int tool, obstructed;

    private long nextNotice;

    private boolean safe(NumenPlayer b, BlockPos p) {
        var state = b.level().getBlockState(p);
        if (!state.is(Blocks.SPAWNER) || b.look().point(p)==null || SpawnerPolicy.protectedAt(b,p)) return false;
        SpawnerPolicy.of(b).remember(b,p);
        var verdict = Permission.judge(b, Action.breakBlock(p,state));
        if (!verdict.allowed() && b.level().getGameTime() >= nextNotice) {
            nextNotice = b.level().getGameTime()+200;
            com.strata.StrataMod.LOG.info("[strata-spawner] pos={} permission={}",p,verdict);
        }
        return verdict.allowed();
    }

    @Override public boolean canRun(NumenPlayer b) {
        long now = b.level().getGameTime();
        if (b.isCreative() || b.isSpectator() || !TacticalSettings.enabled() || !b.onGround() || b.isInWater() || b.isUsingItem()
                || b.containerMenu!=b.inventoryMenu || b.getHealth()<10 || now<next) return false;
        if (target!=null) return now<deadline && safe(b,target) && AutomaticThreats.pursuers(b).isEmpty();
        next=now+6;
        var items=b.getInventory().getNonEquipmentItems();
        tool=-1;
        for(int i=0;i<items.size();i++) if(items.get(i).is(ItemTags.PICKAXES)) { tool=i; break; }
        if(tool<0) return false;
        var feet=b.blockPosition();
        for (var pos:BlockPos.betweenClosed(feet.offset(-4,-3,-4),feet.offset(4,4,4))) {
            if (pos.equals(feet.below()) || !b.level().hasChunkAt(pos) || !safe(b,pos)) continue;
            if (!AutomaticThreats.pursuers(b).isEmpty()) return false;
            obstructed=0;
            target=pos.immutable();
            next=now;
            deadline=now+100;
            return true;
        }
        return false;
    }

    @Override public TaskState tick(NumenPlayer b) {
        b.controls().stop();
        if(!b.getMainHandItem().is(ItemTags.PICKAXES)) b.hotbar().hold(tool);
        var aim=b.look().point(target);
        if(aim!=null && b.getMainHandItem().is(ItemTags.PICKAXES)) {
            if (obstructed>0) {
                int corner = (obstructed-1)%8;
                aim = net.minecraft.world.phys.Vec3.atCenterOf(target).add(
                        (corner&1)==0 ? -.36 : .36, (corner&2)==0 ? -.36 : .36, (corner&4)==0 ? -.36 : .36);
            }
            b.look().at(aim);
            if (b.mouse().on(target)!=null) {
                b.mouse().dig();
            } else if (++obstructed > 8) {
                deadline = b.level().getGameTime();
                com.strata.StrataMod.LOG.info("[strata-spawner] obstructed at={}",target);
            }
        }
        return TaskState.RUNNING;
    }

    @Override public void stop(NumenPlayer b, StopReason why) {
        b.mouse().release();
        target=null;
        next=b.level().getGameTime()+(obstructed>8 ? 100 : 20);
    }
    @Override public String name() { return "strata.spawners"; }
}
