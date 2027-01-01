package com.strata.tactics;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.strata.StrataMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;

/** Per attack order. The native controller owns drawing, cooldown and release. */
public final class BowRelease {
    public enum Decision { FIRE, WAIT, CANCEL }
    private Vec3 origin, target;
    private BlockPos wall;
    private BlockState state;
    private ItemStack weapon;
    private int failures, draw;
    private long until;

    private void reset() {
        origin = null;
        wall = null;
        failures = draw = 0;
    }

    public boolean blocked(NumenPlayer b, LivingEntity e) {
        if (origin != null && (origin.distanceToSqr(b.position()) > 2.25
                || target.distanceToSqr(e.position()) > 4 || b.level().getGameTime() >= until
                || wall != null && b.level().getBlockState(wall) != state)) reset();
        return failures >= 2;
    }

    boolean rejects(BlockPos pos) {
        return failures >= 2 && pos.distToCenterSqr(origin) < 4;
    }

    public int threshold(NumenPlayer b, int original) {
        if (draw == 0 || weapon != b.getUseItem()) return original;
        return b.getTicksUsingItem() >= draw ? 0 : Integer.MAX_VALUE;
    }

    private void remember(NumenPlayer b, LivingEntity e) {
        if (origin == null) {
            origin = b.position();
            target = e.position();
        }
        until = b.level().getGameTime() + 60;
    }

    private void obstruction(NumenPlayer b, BlockPos pos) {
        if (wall == null || !wall.closerThan(pos,2)) failures = 0;
        wall = pos.immutable();
        state = b.level().getBlockState(wall);
        failures++;
        draw = 0;
    }

    void contact(NumenPlayer b, HitResult hit) {
        if (origin == null) return;
        if (hit instanceof BlockHitResult block && origin.distanceToSqr(hit.getLocation()) < 36)
            obstruction(b,block.getBlockPos());
        else {
            wall = null;
            failures = 0;
        }
    }

    public Decision check(NumenPlayer b, LivingEntity e) {
        var stack = b.getUseItem();
        int actual = Math.min(20,b.getTicksUsingItem());
        if (!(stack.getItem() instanceof BowItem) || actual < 3 || !e.isAlive()
                || !Permission.judge(b,Action.attack(e)).allowed()
                || !RangedSupport.enabled(b) || !RangedSupport.usable(b,stack)) return Decision.CANCEL;
        remember(b,e);
        var direct = ArrowSolver.checkBow(b,e,stack,actual);
        boolean valid = direct.verdict() == ArrowSolver.Verdict.HIT;
        if (valid && direct.miss() <= e.getBbWidth() * .5) return Decision.FIRE;
        var fixed = ArrowSolver.precision(b,e,stack,new int[]{actual},direct.wall() != null);
        if (fixed != null) {
            b.look().at(fixed.aim().lookPoint());
            if (!fixed.clear(b.getViewVector(1))) return Decision.CANCEL;
            StrataMod.LOG.debug("[strata-bow] corrected draw={}",actual);
            return Decision.FIRE;
        }
        if (valid) return Decision.FIRE;
        var alternative = ArrowSolver.precision(b,e,stack,ArrowSolver.BOW_DRAWS);
        if (alternative != null) {
            weapon = stack;
            draw = alternative.draw();
            StrataMod.LOG.info("[strata-bow] draw={} adjust={}",actual,draw);
            return draw > actual ? Decision.WAIT : Decision.CANCEL;
        }
        draw = 0;
        if (direct.wall() != null) obstruction(b,direct.wall().getBlockPos());
        StrataMod.LOG.debug("[strata-bow] cancel={} failures={}",direct.verdict(),failures);
        return Decision.CANCEL;
    }
}
