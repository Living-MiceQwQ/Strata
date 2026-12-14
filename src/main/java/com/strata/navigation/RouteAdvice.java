package com.strata.navigation;

import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.CompanionTickDispatcher;
import com.dwinovo.numen.nav.Trip;
import com.dwinovo.numen.pathing.plan.MoveKind;
import com.dwinovo.numen.pathing.search.Route;
import com.dwinovo.numen.task.move.MoveToTaskRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.monster.piglin.PiglinAi;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.Map;

/** Advisory events for a live walk. Each situation is reported once, including across replans. */
public final class RouteAdvice {
    private static final String EVENT = "strata_route_advice";
    private static final List<EquipmentSlot> ARMOR = List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST,
            EquipmentSlot.LEGS, EquipmentSlot.FEET);
    private static NumenApi events;
    private long nextCheck;
    private Hint previous;

    private record Hint(String kind, BlockPos destination, boolean carried) {}

    public static void register(NumenApi numen) {
        numen.registerEventType(EVENT, false);
        events = numen;
    }

    public static RouteAdvice of(NumenPlayer body) {
        return body.state(RouteAdvice.class, RouteAdvice::new);
    }

    public void check(NumenPlayer body, MoveToTaskRecord record, Trip trip) {
        var level = body.level();
        long now = level.getGameTime();
        if (now < nextCheck || events == null || !EventTypes.isRegistered(EVENT)
                || body.isPassenger() || body.isUnderWater() || body.isOnFire() || body.isInLava()
                || body.hurtTime > 0 || body.isUsingItem() || trip.plannedDive() || trip.plannedFall()
                || !body.onGround() && !body.isInWater()
                || record != CompanionTickDispatcher.currentTaskFor(body.getUUID())) return;
        nextCheck = now + 20;
        boolean nether = level.dimension() == Level.NETHER;
        if (nether && PiglinAi.isWearingSafeArmor(body)) {
            previous = null;
            return;
        }
        List<Route.Leg> legs = trip.remaining();
        if (legs.isEmpty()) return;
        Hint hint;
        String text;
        var carried = body.getInventory().getNonEquipmentItems();
        if (nether) {
            if (!piglinRisk(body, legs)) return;
            boolean packed = carried.stream().anyMatch(item -> item.is(ItemTags.PIGLIN_SAFE_ARMOR));
            hint = new Hint("gold", trip.toward(), packed);
            text = "This route crosses piglin territory. "
                    + (packed ? "Equip a piece of gold armor from your inventory." : "Obtain and wear a piece of gold armor.");
        } else {
            if (!longChannel(level, legs)) return;
            boolean packed = carried.stream().anyMatch(item -> item.is(ItemTags.BOATS) || item.is(ItemTags.CHEST_BOATS));
            hint = new Hint("boat", trip.toward(), packed);
            text = "Your route crosses at least 40 blocks of open surface water. A boat would be faster. "
                    + (packed ? "You have a boat." : "Consider making one.")
                    + " Check the landing place and board before requesting a boat trip.";
        }
        if (hint.equals(previous)) return;
        previous = hint;
        events.emit(body, EVENT, Map.of("task_id", record.publicId(), "kind_of_advice", hint.kind()),
                text + " Your current walk is still running. Let it continue if you choose the existing route.", true);
    }

    private static boolean piglinRisk(NumenPlayer body, List<Route.Leg> legs) {
        var level = body.level();
        if (!level.getEntitiesOfClass(Piglin.class, body.getBoundingBox().inflate(24)).isEmpty()) return true;
        for (var leg : legs) {
            BlockPos pos = leg.maneuver().to();
            if (!level.hasChunkAt(pos)) continue;
            var biome = level.getBiome(pos);
            if (biome.is(Biomes.CRIMSON_FOREST) || biome.is(Biomes.NETHER_WASTES)) return true;
        }
        return false;
    }

    private static boolean longChannel(ServerLevel level, List<Route.Leg> legs) {
        if (legs.size() < Channel.MIN) return false;
        Channel run = new Channel();
        for (var leg : legs) {
            var move = leg.maneuver();
            if (run.visit(move.kind() == MoveKind.SWIM || move.wading() ? surface(level, move.to()) : null)) return true;
        }
        return false;
    }

    private static BlockPos surface(ServerLevel level, BlockPos feet) {
        if (!level.hasChunkAt(feet)) return null;
        var water = feet;
        if (level.getBlockState(feet).isAir()) water = feet.below();
        else if (level.getBlockState(feet.above()).is(Blocks.WATER)) water = feet.above();
        // Check hull width and seated headroom. A thin channel, a cave dive or a waterfall is insufficient.
        for (var pos : BlockPos.betweenClosed(water.offset(-1, 0, -1), water.offset(1, 0, 1))) {
            if (!level.hasChunkAt(pos) || !level.getBlockState(pos).is(Blocks.WATER)
                    || !level.getFluidState(pos).isSource() || !level.isEmptyBlock(pos.above())
                    || !level.isEmptyBlock(pos.above(2))) return null;
        }
        return water;
    }

    static final class Channel {
        static final int MIN = 40;
        private BlockPos previous;
        private int length;

        boolean visit(BlockPos cell) {
            if (cell == null) length = 0;
            else if (previous == null || previous.getY() != cell.getY() || previous.distSqr(cell) > 2) length = 1;
            else if (!previous.equals(cell)) length++;
            previous = cell;
            return length >= MIN;
        }
    }

    public static boolean protectedSlot(NumenPlayer body, EquipmentSlot slot, ItemStack upgrade) {
        if (slot == null || body.level().dimension() != Level.NETHER) return false;
        if (!body.getItemBySlot(slot).is(ItemTags.PIGLIN_SAFE_ARMOR)) return false;
        int pieces = 0;
        for (var worn : ARMOR) {
            if (body.getItemBySlot(worn).is(ItemTags.PIGLIN_SAFE_ARMOR)) pieces++;
        }
        return protect(true, true, pieces, upgrade.is(ItemTags.PIGLIN_SAFE_ARMOR));
    }

    static boolean protect(boolean nether, boolean safe, int pieces, boolean upgradeSafe) {
        return nether && safe && pieces == 1 && !upgradeSafe;
    }
}
