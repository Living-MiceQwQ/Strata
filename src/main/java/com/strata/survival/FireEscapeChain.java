package com.strata.survival;

import com.dwinovo.numen.api.entity.Controls.Key;
import com.dwinovo.numen.api.entity.Faces;
import com.dwinovo.numen.api.entity.Hotbar;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskState;
import com.dwinovo.numen.api.task.reflex.Reflex;
import com.strata.StrataMod;
import com.strata.navigation.UnstableEdits;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.function.Predicate;

/** Removes continuous fire exposure, then extinguishes residual fire using vanilla controls. */
public final class FireEscapeChain implements Task, Reflex {
    public static final String ID = "strata_fire_escape";
    private static final int RECLAIM_TICKS = 46; // Preserve the original total source lifetime.
    private static final int NO_PROGRESS_TICKS = 10;
    private static final int SHORE_TICKS = 36;
    private static final int SURFACE_TICKS = 24;
    private static final double SHORE_RANGE = 2;
    private static final double PROGRESS = 0.12;

    private enum Stage { SHORE, SURFACE, PEARL, IN_FLIGHT, POTION, APPLE, RETRY }

    private Stage stage = Stage.SHORE;
    private Level level;
    private BlockPos surface;
    private Vec3 shore;
    private double bestProgress;
    private long lastProgressAt;
    private long stageEnds;
    private long nextClick;
    private boolean inEscape;
    private boolean threwPearl;
    private ItemStack using = ItemStack.EMPTY;
    private InteractionHand usingHand;

    @Override
    public boolean canRun(NumenPlayer body) {
        if (!body.isAlive() || body.getAbilities().invulnerable || body.isSpectator() || body.reflexPaused(ID)) {
            return false;
        }
        if (level != body.level()) {
            resetLava();
            level = body.level();
            nextClick = 0;
        }
        Dousing water = water(body);
        boolean reclaim = water.available(body);
        if (body.hasEffect(MobEffects.FIRE_RESISTANCE)) {
            resetLava();
            return reclaim;
        }
        LavaTerrain terrain = new LavaTerrain(body);
        if (body.isInLava() || (inEscape && terrain.aboveLava())) {
            return true;
        }
        resetLava();
        if (reclaim) {
            return true;
        }
        if (!body.isOnFire() || now(body) < nextClick) {
            return false;
        }
        return terrain.touchingFire() != null || canDouse(body);
    }

    @Override
    public TaskState tick(NumenPlayer body) {
        body.controls().releaseAll();
        if (body.isSleeping()) {
            body.stopSleeping();
        }
        LavaTerrain terrain = new LavaTerrain(body);
        if (!body.hasEffect(MobEffects.FIRE_RESISTANCE) && (body.isInLava() || (inEscape && terrain.aboveLava()))) {
            escapeLava(body, terrain);
        } else if (water(body).available(body)) {
            reclaim(body);
        } else if (body.isOnFire()) {
            BlockPos flame = terrain.touchingFire();
            if (flame != null) {
                breakFire(body, flame);
            } else if (canDouse(body)) {
                douse(body);
            }
        }
        return TaskState.RUNNING;
    }

    private void escapeLava(NumenPlayer body, LavaTerrain terrain) {
        long tick = now(body);
        if (!inEscape || (stage == Stage.RETRY && tick >= stageEnds)) {
            inEscape = true;
            surface = terrain.surface();
            shore = terrain.nearShore(surface, SHORE_RANGE);
            stage = Stage.SHORE;
            stageEnds = tick + SHORE_TICKS;
            lastProgressAt = tick;
            bestProgress = Double.POSITIVE_INFINITY;
        }
        body.controls().press(Key.JUMP);
        if (stage == Stage.SHORE) {
            if (shore != null && tick < stageEnds && swimToShore(body, tick)) {
                return;
            }
            stage = Stage.SURFACE;
            stageEnds = tick + SURFACE_TICKS;
        }
        if (stage == Stage.SURFACE) {
            if (trySupport(body, terrain, tick)) {
                return;
            }
            stage = Stage.PEARL;
        }
        if (stage == Stage.PEARL) {
            if (!threwPearl && !AirRescue.of(body).awaitingPearl(body) && throwToShore(body, terrain)) {
                return;
            }
            stage = Stage.POTION;
        }
        if (stage == Stage.IN_FLIGHT) {
            if (tick <= stageEnds) {
                return;
            }
            stage = Stage.POTION;
        }
        if (stage == Stage.POTION) {
            if (consume(body, FireEscapeChain::fireResistancePotion)) {
                return;
            }
            stage = Stage.APPLE;
        }
        if (stage == Stage.APPLE && consume(body, stack -> stack.is(Items.ENCHANTED_GOLDEN_APPLE))) {
            return;
        }
        if (stage != Stage.RETRY) {
            stage = Stage.RETRY;
            stageEnds = tick + NO_PROGRESS_TICKS;
        }
    }

    private boolean swimToShore(NumenPlayer body, long tick) {
        double across = Math.hypot(shore.x - body.getX(), shore.z - body.getZ());
        double remaining = across + Math.max(0, shore.y - body.getY()) * 0.5;
        if (remaining < bestProgress - PROGRESS) {
            bestProgress = remaining;
            lastProgressAt = tick;
        }
        if (tick - lastProgressAt >= NO_PROGRESS_TICKS) {
            return false;
        }
        body.look().faceToward(shore.x, shore.z);
        body.controls().set(Key.FORWARD, across > 0.12);
        return true;
    }

    private boolean trySupport(NumenPlayer body, LavaTerrain terrain, long tick) {
        BlockPos under = BlockPos.containing(body.getX(), surface == null ? body.getY() : surface.getY(), body.getZ());
        if (surface != null && body.level().getFluidState(under).is(FluidTags.LAVA)) {
            surface = under;
        }
        int slot = find(body, stack -> supportBlock(stack) != null);
        if (slot < 0 || tick >= stageEnds || !terrain.canSurface(surface)) {
            return false;
        }
        if (!terrain.halfwayOut(surface)) {
            return true;
        }
        Block placed = supportBlock(body.getInventory().getItem(slot));
        BlockPos pos = surface;
        var level = body.level();
        Faces.Face face = Faces.inSight(level, body.getEyePosition(), body.blockInteractionRange(), pos, placed);
        if (face == null || UnstableEdits.releasesGravityBlock(level, pos, placed.defaultBlockState())) {
            return false;
        }
        body.hotbar().hold(slot);
        ItemStack held = body.getMainHandItem();
        if (supportBlock(held) != placed || !canAlter(body, pos, held.getItem()) || !level.mayInteract(body, face.clicked())
                || !Permission.judge(body, Action.useBlock(face.clicked(), level.getBlockState(face.clicked()))).allowed()) {
            return false;
        }
        body.look().at(face.point());
        BlockHitResult aimed = body.mouse().on(face.clicked());
        if (aimed == null || aimed.getDirection() != face.side()) {
            return false;
        }
        boolean sneaking = body.isShiftKeyDown();
        body.setShiftKeyDown(true);
        try {
            body.gameMode.useItemOn(body, level, held, InteractionHand.MAIN_HAND, aimed);
        } finally {
            body.setShiftKeyDown(sneaking);
        }
        if (level.getBlockState(pos).is(placed)) {
            body.controls().release(Key.JUMP);
            StrataMod.LOG.info("[strata-fire] {} placed lava support at {}", body.getScoreboardName(), pos.toShortString());
            return true;
        }
        return false;
    }

    private static Block supportBlock(ItemStack stack) {
        if (stack.getItem() instanceof BlockItem item) {
            Block block = item.getBlock();
            if (!(block instanceof FallingBlock || block instanceof TntBlock)
                    && !block.defaultBlockState().is(BlockTags.FIRE)
                    && !block.defaultBlockState().is(Blocks.MAGMA_BLOCK)
                    && block.defaultBlockState().isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) {
                return block;
            }
        }
        return null;
    }

    private boolean throwToShore(NumenPlayer body, LavaTerrain terrain) {
        if (!body.getEnderPearls().isEmpty()) return false;
        var order=com.dwinovo.numen.api.task.CompanionTickDispatcher.currentTaskFor(body.getUUID());
        if ((order instanceof com.strata.tactics.VexOrderRecord vex && vex.attacks()
                || !com.strata.tactics.CombatEngagement.of(body).activeTarget().isEmpty())
                && !com.strata.tactics.TacticalSettings.maySpendTacticalPearl(body.getInventory().countItem(Items.ENDER_PEARL)))
            return false;
        if (find(body, stack -> stack.is(Items.ENDER_PEARL) && !body.getCooldowns().isOnCooldown(stack)) < 0) {
            return false;
        }
        LavaPearl shot = LavaPearl.aim(body, terrain, surface);
        if (shot == null) {
            return false;
        }
        body.look().at(body.getEyePosition().add(shot.facing()));
        Hotbar.Grip grip = body.hotbar().grip(Items.ENDER_PEARL);
        if (!use(body, grip, Items.ENDER_PEARL)) {
            return false;
        }
        threwPearl = true;
        stage = Stage.IN_FLIGHT;
        stageEnds = now(body) + shot.ticks() + 3;
        StrataMod.LOG.info("[strata-fire] {} threw a pearl toward dry ground", body.getScoreboardName());
        return true;
    }

    private boolean consume(NumenPlayer body, Predicate<ItemStack> accepts) {
        if (usingHand != null && body.isUsingItem() && body.getUsedItemHand() == usingHand && body.getUseItem() == using) {
            return true;
        }
        using = ItemStack.EMPTY;
        usingHand = null;
        int slot = find(body, accepts);
        if (slot < 0) {
            return false;
        }
        body.hotbar().hold(slot);
        ItemStack held = body.getMainHandItem();
        if (!accepts.test(held) || body.getCooldowns().isOnCooldown(held)) {
            return false;
        }
        body.gameMode.useItem(body, body.level(), held, InteractionHand.MAIN_HAND);
        if (body.isUsingItem() && body.getUsedItemHand() == InteractionHand.MAIN_HAND && body.getUseItem() == held) {
            using = held;
            usingHand = InteractionHand.MAIN_HAND;
            StrataMod.LOG.info("[strata-fire] {} using {}", body.getScoreboardName(), held.getHoverName().getString());
            return true;
        }
        return false;
    }

    static boolean fireResistancePotion(ItemStack stack) {
        if (!stack.is(Items.POTION)) {
            return false;
        }
        var contents = stack.get(DataComponents.POTION_CONTENTS);
        if (contents != null) {
            for (var effect : contents.getAllEffects()) {
                if (effect.is(MobEffects.FIRE_RESISTANCE)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void breakFire(NumenPlayer body, BlockPos pos) {
        Vec3 aim = body.look().point(pos);
        if (aim != null) {
            body.look().at(aim);
            if (body.mouse().on(pos) != null) {
                body.mouse().dig();
                if (!body.level().getBlockState(pos).is(BlockTags.FIRE)) {
                    StrataMod.LOG.info("[strata-fire] {} put out the flame at {}", body.getScoreboardName(), pos.toShortString());
                    return;
                }
            }
        }
        nextClick = now(body) + 3;
    }

    private static boolean canDouse(NumenPlayer body) {
        return body.onGround() && !body.isInWater()
                && !body.level().environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES, body.blockPosition())
                && find(body, stack -> stack.is(Items.WATER_BUCKET)) >= 0;
    }

    private void douse(NumenPlayer body) {
        var level = body.level();
        BlockPos source = body.blockPosition();
        nextClick = now(body) + 4;
        if (!level.getFluidState(source).isEmpty() || !canAlter(body, source, Items.WATER_BUCKET)) {
            return;
        }
        for (Faces.Face face : Faces.inSightAll(level, body.getEyePosition(), body.blockInteractionRange(), source, Blocks.WATER)) {
            if (level.getBlockState(face.clicked()).getBlock() instanceof LiquidBlockContainer
                    || !face.clicked().relative(face.side()).equals(source)) {
                continue;
            }
            body.look().at(face.point());
            BlockHitResult hit = body.mouse().itemRayOn(ClipContext.Fluid.NONE, face.clicked());
            if (hit == null || hit.getDirection() != face.side()) {
                continue;
            }
            Hotbar.Grip grip = body.hotbar().grip(Items.WATER_BUCKET);
            if (use(body, grip, Items.WATER_BUCKET) && isWaterSource(level, source)) {
                Dousing water = water(body);
                water.level = level;
                water.pos = source.immutable();
                water.placedAt = now(body);
                StrataMod.LOG.info("[strata-fire] {} placed water to put out fire", body.getScoreboardName());
            }
            return;
        }
    }

    private static void reclaim(NumenPlayer body) {
        Dousing water = water(body);
        if (!readyToReclaim(now(body) - water.placedAt, body.isOnFire())
                || !canAlter(body, water.pos, Items.BUCKET)) {
            return;
        }
        body.look().at(Vec3.atCenterOf(water.pos));
        if (body.mouse().itemRayOn(ClipContext.Fluid.SOURCE_ONLY, water.pos) != null) {
            Hotbar.Grip grip = body.hotbar().grip(Items.BUCKET);
            if (use(body, grip, Items.BUCKET) && !isWaterSource(body.level(), water.pos)) {
                water.pos = null;
                StrataMod.LOG.info("[strata-fire] {} reclaimed the extinguishing water elapsedTicks={}",
                        body.getScoreboardName(), now(body) - water.placedAt);
            }
        }
    }

    static boolean readyToReclaim(long elapsed, boolean burning) {
        return elapsed >= 1 && !burning;
    }

    private static boolean canAlter(NumenPlayer body, BlockPos pos, Item item) {
        return body.level().mayInteract(body, pos)
                && Permission.judge(body, Action.place(pos, body.level().getBlockState(pos), item)).allowed();
    }

    private static boolean use(NumenPlayer body, Hotbar.Grip grip, Item expected) {
        if (!grip.ready()) {
            return false;
        }
        ItemStack held = body.getItemInHand(grip.hand());
        return held.is(expected) && body.gameMode.useItem(body, body.level(), held, grip.hand()).consumesAction();
    }

    private static int find(NumenPlayer body, Predicate<ItemStack> accepts) {
        var items = body.getInventory().getNonEquipmentItems();
        for (int i = 0; i < items.size(); i++) {
            if (accepts.test(items.get(i))) {
                return i;
            }
        }
        return accepts.test(body.getOffhandItem()) ? Hotbar.OFFHAND : -1;
    }

    private static boolean isWaterSource(Level level, BlockPos pos) {
        var fluid = level.getFluidState(pos);
        return fluid.isSource() && fluid.is(FluidTags.WATER);
    }

    private static long now(NumenPlayer body) {
        return body.level().getGameTime();
    }

    private static Dousing water(NumenPlayer body) {
        return body.state(Dousing.class, Dousing::new);
    }

    static boolean reclaimingWater(NumenPlayer body) {
        return water(body).available(body);
    }

    private static final class Dousing {
        private Level level;
        private BlockPos pos;
        private long placedAt;

        private boolean available(NumenPlayer body) {
            if (pos != null && (body.level() != level || !body.isAlive()
                    || now(body) - placedAt > RECLAIM_TICKS || !isWaterSource(level, pos)
                    || find(body, stack -> stack.is(Items.BUCKET)) < 0)) {
                pos = null;
            }
            return pos != null;
        }
    }

    private void resetLava() {
        inEscape = false;
        stage = Stage.SHORE;
        shore = null;
        surface = null;
        threwPearl = false;
    }

    @Override
    public void stop(NumenPlayer body, StopReason reason) {
        if (usingHand != null && body.isUsingItem() && body.getUsedItemHand() == usingHand && body.getUseItem() == using) {
            body.stopUsingItem();
        }
        using = ItemStack.EMPTY;
        usingHand = null;
        if (reason == StopReason.BODY_GONE) {
            resetLava();
            water(body).pos = null;
        }
    }

    @Override public String name() { return ID; }
    @Override public String id() { return ID; }
    @Override public String describe() { return "脱离火焰和熔岩并自行灭火"; }
}
