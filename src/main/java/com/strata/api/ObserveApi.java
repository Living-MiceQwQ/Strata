package com.strata.api;

import com.dwinovo.numen.api.brain.CompanionLoops;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.*;
import com.dwinovo.numen.api.task.CompanionTickDispatcher;
import com.dwinovo.numen.build.BuildStates;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import com.strata.agent.Abilities;
import com.strata.body.BodySchedule;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import java.util.*;

public final class ObserveApi {
    private ObserveApi() {}
    public record Player(String name) {}
    public record Area(BlockPos center, int radius) {}
    public record Region(BlockPos from, BlockPos to) {}
    public record Cell(BlockPos pos, String name) {}
    public record Seen(String type, String id, String name, BlockPos pos, double health, String target) {}
    public record Position(int x, int y, int z, String dimension, String observed_epoch) {}
    public record Snapshot(String id, String name, String dimension, Position pos, String mode, String game_mode,
                           double health, double hp, double max_hp, int armor, int food, int hunger,
                           Map<String, String> equipped, String mainhand, String offhand, long storage_free,
                           boolean sleeping, boolean using_item, String task, String controller,
                           int nearby_hostiles, String target) {}
    public record Watch(String name, @Omitted("disabled") Optional<Double> health_below,
                        @Omitted("disabled") Optional<Integer> hostile_count_below,
                        @Omitted("disabled") Optional<Boolean> equipment_broken,
                        @Omitted("disabled") Optional<Integer> no_progress_seconds,
                        @Omitted("300 seconds") Optional<Integer> timeout) {}

    private static ApiError error(String detail) { return new ApiError(ErrorKind.BAD_ARGUMENT, detail, null); }
    private static ServerPlayer find(NumenPlayer b, String name) {
        var player = TargetLookup.resolvePlayer(b.level(), name);
        if (player == null) throw error("Player offline: " + name);
        return player;
    }

    @Fn("Inspect an online player (name, kind@hex, or UUID), including nearby hostile count within 24 blocks.")
    public static Snapshot player(ServerCall call, Player args) { return inspect(find(call.her(), args.name()), call.her()); }

    private static String item(ItemStack stack) {
        return stack.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    static Snapshot inspect(ServerPlayer p, NumenPlayer observer) {
        var task = CompanionTickDispatcher.currentTaskFor(p.getUUID());
        var mobs = hostiles(p);
        String target = p instanceof NumenPlayer bot ? com.strata.tactics.CombatEngagement.of(bot).activeTarget() : "";
        String dimension = p.level().dimension().identifier().toString();
        var at = p.blockPosition();
        var pos = new Position(at.getX(), at.getY(), at.getZ(), dimension, Observation.of(observer).epoch());
        String gameMode = p.gameMode.getGameModeForPlayer().getName();
        double hp = p.getHealth();
        int hunger = p.getFoodData().getFoodLevel();
        var equipped = new LinkedHashMap<String, String>();
        for (var slot : List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
                EquipmentSlot.FEET, EquipmentSlot.OFFHAND)) {
            var stack = p.getItemBySlot(slot);
            if (!stack.isEmpty()) equipped.put(slot.getName(), item(stack));
        }
        long freeSlots = p.getInventory().getNonEquipmentItems().stream().filter(ItemStack::isEmpty).count();
        return new Snapshot(EntityLabel.of(p), p.getScoreboardName(), dimension, pos,
                gameMode, gameMode, hp, hp, p.getMaxHealth(), p.getArmorValue(), hunger, hunger,
                equipped, item(p.getMainHandItem()), item(p.getOffhandItem()), freeSlots,
                p.isSleeping(), p.isUsingItem(), task == null ? "" : task.getToolName(),
                p instanceof NumenPlayer b ? BodySchedule.of(b).owner() : "", mobs.size(), target);
    }

    private static List<Mob> hostiles(ServerPlayer p) {
        return p.level().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(24),
                mob -> mob instanceof Enemy && mob.isAlive() && mob.distanceToSqr(p) <= 576);
    }

    @Fn("Up to 128 loaded living entities in this dimension, radius 1..64. IDs use kind@hex format.")
    public static List<Seen> entities(ServerCall call, Area area) {
        if (area.radius() < 1 || area.radius() > 64) throw error("Radius must be 1..64");
        var center = area.center().getCenter();
        var level = (ServerLevel) call.her().level();
        if (!level.hasChunkAt(area.center())) throw error("Center chunk unloaded");
        return level.getEntitiesOfClass(LivingEntity.class, new AABB(area.center()).inflate(area.radius()),
                e -> e.isAlive() && e.distanceToSqr(center) <= area.radius() * area.radius()).stream()
                .limit(128).map(e -> new Seen(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString(),
                        EntityLabel.of(e),
                        e instanceof ServerPlayer sp ? sp.getScoreboardName()
                                : (e.hasCustomName() ? e.getCustomName().getString() : ""),
                        e.blockPosition(), e.getHealth(),
                        e instanceof Mob m && m.getTarget() != null ? EntityLabel.of(m.getTarget()) : "")).toList();
    }

    @Fn("Read a loaded box in this dimension. Inclusive corners, at most 512 cells. No NBT.")
    public static List<Cell> blocks(ServerCall call, Region box) {
        long size = 1;
        for (long delta : new long[]{(long)box.to().getX()-box.from().getX(), (long)box.to().getY()-box.from().getY(),
                (long)box.to().getZ()-box.from().getZ()}) {
            size *= Math.abs(delta) + 1;
            if (size > 512) throw error("At most 512 cells");
        }
        var level = (ServerLevel) call.her().level();
        var cells = new ArrayList<Cell>();
        for (var p : BlockPos.betweenClosed(box.from(), box.to())) {
            if (!level.isInWorldBounds(p) || !level.hasChunkAt(p)) throw error("Unloaded or out of bounds: " + p);
            cells.add(new Cell(p.immutable(), BuildStates.written(level.getBlockState(p))));
        }
        return cells;
    }

    private static final class Monitor {
        Watch rule;
        UUID player;
        long deadline, lastProgress;
        int samples, count;
        double health;
        BlockPos pos;
        int worn;
    }
    private static Monitor monitor(NumenPlayer b) { return b.state(Monitor.class, Monitor::new); }

    private static int equipped(ServerPlayer p) {
        int slots = 0;
        for (var slot : EquipmentSlot.values()) if (!p.getItemBySlot(slot).isEmpty()) slots |= 1 << slot.ordinal();
        return slots;
    }

    @Fn("Watch one player until the first condition or timeout. Replaces your previous watch. Equipment loss includes unequipping. No progress means unchanged position, HP and hostile count.")
    public static String watch(ServerCall call, Watch rule) {
        var p = find(call.her(), rule.name());
        int timeout = rule.timeout().orElse(300);
        if (timeout < 1 || timeout > 3600 || rule.no_progress_seconds().orElse(1) < 1)
            throw error("Use positive seconds, timeout <= 3600");
        var m = monitor(call.her());
        m.player = p.getUUID();
        m.rule = rule;
        m.lastProgress = call.her().level().getGameTime();
        m.deadline = m.lastProgress + 20L * timeout;
        m.worn = equipped(p);
        m.health = p.getHealth();
        m.pos = p.blockPosition();
        m.count = hostiles(p).size();
        m.samples = 0;
        return p.getScoreboardName();
    }

    @Fn("Cancel the active watch.")
    public static void unwatch(ServerCall call) { clear(call.her()); }

    public static void clear(NumenPlayer b) { monitor(b).rule = null; }
    public static String watching(NumenPlayer b) {
        var rule = monitor(b).rule;
        return rule == null ? "" : rule.name();
    }

    public static void tick(NumenPlayer b) {
        var m = monitor(b);
        if (m.rule == null) return;
        if (!Abilities.live(b).remote()) { clear(b); return; }
        if (++m.samples % 10 != 0) return;
        long now = b.level().getGameTime();
        var p = b.level().getServer().getPlayerList().getPlayer(m.player);
        var rule = m.rule;
        String reason;
        if (p == null) reason = "offline";
        else {
            int count = hostiles(p).size();
            if (m.count != count || m.health != p.getHealth() || !m.pos.equals(p.blockPosition())) m.lastProgress = now;
            m.pos = p.blockPosition();
            m.count = count;
            m.health = p.getHealth();
            if (m.health < rule.health_below().orElse(-1d)) reason = "health_below";
            else if (m.count < rule.hostile_count_below().orElse(-1)) reason = "hostile_count_below";
            else if (rule.equipment_broken().orElse(false) && (m.worn & ~equipped(p)) != 0) reason = "equipment_slot_emptied";
            else if (now - m.lastProgress >= 20L * rule.no_progress_seconds().orElse(Integer.MAX_VALUE)) reason = "no_progress";
            else if (now >= m.deadline) reason = "timeout";
            else { m.worn = equipped(p); return; }
        }
        clear(b);
        String text = rule.name() + " " + reason + " hp=" + m.health + " nearby_hostiles=" + m.count + " pos=" + m.pos;
        CompanionLoops.get(b.getUUID()).ifPresent(loop -> loop.submitEvent("strata_watch", text));
    }
}
