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
    private final java.util.Set<Hint> issued = new java.util.HashSet<>();
    private String currentTask;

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
        if (!record.publicId().equals(currentTask)) {
            issued.clear();
            currentTask = record.publicId();
        }
        boolean nether = level.dimension() == Level.NETHER;
        if (nether && PiglinAi.isWearingSafeArmor(body)) {
            issued.removeIf(h -> h.kind().equals("gold"));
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
            boolean unshielded = !body.getMainHandItem().is(net.minecraft.world.item.Items.SHIELD)
                    && !body.getOffhandItem().is(net.minecraft.world.item.Items.SHIELD);
            if (!longChannel(level, legs, unshielded ? 8 : Channel.MIN)) return;
            boolean packed = carried.stream().anyMatch(item -> item.is(ItemTags.BOATS) || item.is(ItemTags.CHEST_BOATS));
            hint = new Hint("boat", trip.toward(), packed);
            text = (unshielded ? "No shield in hand. Use a boat for this open water crossing. "
                    : "Your route crosses at least 40 blocks of open surface water. A boat would be faster. ")
                    + (packed ? "You have a boat." : "Consider making one.")
                    + " With a clear crossing and landing, strata.move.travel can deploy a plain boat automatically.";
        }
        if (!issued.add(hint)) return;
        events.emit(body, EVENT, Map.of("task_id", record.publicId(), "kind_of_advice", hint.kind()),
                text + " Check whether this route is still relevant before acting.", false);
    }

    static void deployed(NumenPlayer body, MoveToTaskRecord record, BlockPos launch, BlockPos shore) {
        if (events != null && EventTypes.isRegistered(EVENT))
            events.emit(body, EVENT, Map.of("task_id",record.publicId(),"kind_of_advice","boat_deployed"),
                    "Used one carried boat at " + launch.toShortString() + ". Landing near " + shore.toShortString()
                            + " planned. The boat will stay in the world.", false);
    }

    void shore(NumenPlayer body, MoveToTaskRecord record, BlockPos destination) {
        if (events == null || !EventTypes.isRegistered(EVENT)) return;
        if (!record.publicId().equals(currentTask)) {
            issued.clear();
            currentTask = record.publicId();
        }
        if (issued.add(new Hint("boat",destination,false))) {
            events.emit(body, EVENT, Map.of("task_id",record.publicId(),"kind_of_advice","boat"),
                    "Open water ahead with a visible landing. strata.move.travel can deploy a carried plain boat. No boat crafted.", false);
        }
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

    private static boolean longChannel(ServerLevel level, List<Route.Leg> legs, int minimum) {
        if (legs.size() < minimum) return false;
        Channel run = new Channel();
        for (var leg : legs) {
            var move = leg.maneuver();
            if (run.visit(move.kind() == MoveKind.SWIM || move.wading() ? surface(level, move.to()) : null) || run.length >= minimum) return true;
        }
        return false;
    }

    static BlockPos surface(ServerLevel level, BlockPos feet) {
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

    private final java.util.EnumMap<EquipmentSlot,net.minecraft.world.item.Item> chosen =
            new java.util.EnumMap<>(EquipmentSlot.class);

    public void wear(NumenPlayer body, net.minecraft.world.item.Item item) {
        for (var slot : ARMOR) if (body.getItemBySlot(slot).is(item)) chosen.put(slot,item);
    }

    public Map<EquipmentSlot,net.minecraft.world.item.Item> choices() { return Map.copyOf(chosen); }
    public void restore(Map<EquipmentSlot,net.minecraft.world.item.Item> slots) { chosen.putAll(slots); }

    public void reconcile(NumenPlayer body) {
        chosen.entrySet().removeIf(e -> !body.getItemBySlot(e.getKey()).is(e.getValue()));
    }

    public static boolean protectedSlot(NumenPlayer body, EquipmentSlot slot, ItemStack upgrade) {
        if (slot == null) return false;
        var choice = of(body).chosen.get(slot);
        if (choice != null && body.getItemBySlot(slot).is(choice)) return true;
        if (body.level().dimension() != Level.NETHER) return false;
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
