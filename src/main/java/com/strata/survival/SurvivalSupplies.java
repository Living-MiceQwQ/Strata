package com.strata.survival;

import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.brain.CompanionLoops;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.event.NumenEvents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class SurvivalSupplies {
    public static final String EVENT = "strata_survival_supplies";
    private static final int CHECK_INTERVAL = 20;
    private static final double MIN_FOOD_RESERVE = 150;
    private static final double CLEAR_FOOD_RESERVE = 200;
    private static final int MIN_ROCKETS = 32;
    private static final int LOW_FREE_SLOTS = 5;
    private static final int CLEAR_FREE_SLOTS = 8;
    private static final long REEMIT_COOLDOWN_TICKS = 1200L;
    private static NumenApi events;

    private Map<String, String> previousShortages;
    private final Map<String, Long> lastNotified = new java.util.HashMap<>();

    private static final String DAY = "strata_daylight";
    private Boolean night;
    private void daylight(NumenPlayer body) {
        boolean overworld = body.level().dimension()==net.minecraft.world.level.Level.OVERWORLD;
        long time=body.level().getDayTime();
        boolean dark=com.strata.navigation.SurvivalPolicy.night(time);
        if (overworld && night!=null && night==dark) return;
        if (night==null && !overworld) return;
        var loop=CompanionLoops.get(body.getUUID());
        if (loop.isEmpty()) return;
        boolean notify=overworld && (night!=null || dark);
        night=overworld ? dark : null;
        String message=dark ? "Nightfall. Hostile mobs spawn in dark areas. Sleep if possible; otherwise prefer well-lit shelter or underground tasks. Avoid unnecessary surface exposure."
                : "Daybreak. Surface risk reduced.";
        var queue=(SupplyInbox)(Object)loop.get().inbox();
        var update=notify ? NumenEvents.entry(time,DAY,Map.of(),message,System.currentTimeMillis(),false) : null;
        if (!queue.strata$refreshNotice(DAY,update) && notify) events.emit(body,DAY,Map.of(),message,false);
    }

    private SurvivalSupplies() {}

    public static void register(NumenApi numen) {
        numen.registerEventType(EVENT, false);
        numen.registerEventType(DAY,false);
        events = numen;
    }

    public static void tick(MinecraftServer server) {
        if (events == null || !EventTypes.isRegistered(EVENT)) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player instanceof NumenPlayer body) {
                var state=body.state(SurvivalSupplies.class, SurvivalSupplies::new);
                if (body.isCreative() || body.isSpectator()) {
                    if (state.survivalTicks != 0) {
                        state.survivalTicks = 0;
                        state.check(body);
                    }
                    continue;
                }
                if (state.survivalTicks < 20) state.survivalTicks++;
                state.daylight(body);
                if (state.survivalTicks >= 20 && server.getTickCount() % CHECK_INTERVAL == 0) state.check(body);
            }
        }
    }

    private int survivalTicks;

    private void check(NumenPlayer body) {
        if (!body.isAlive() || body.gameMode.getGameModeForPlayer() != GameType.SURVIVAL) {
            if (previousShortages == null || !previousShortages.isEmpty()) {
                refresh(body, null);
                previousShortages = Map.of();
            }
            return;
        }
        List<ItemStack> carried = body.getInventory().getNonEquipmentItems();
        List<ItemStack> equipped = List.of(body.getItemBySlot(EquipmentSlot.HEAD), body.getItemBySlot(EquipmentSlot.CHEST),
                body.getItemBySlot(EquipmentSlot.LEGS), body.getItemBySlot(EquipmentSlot.FEET), body.getOffhandItem());
        Map<String, String> shortages = shortages(carried, equipped, previousShortages);
        if (shortages.containsKey("water_bucket")
                && (FireEscapeChain.reclaimingWater(body) || com.strata.navigation.FallRescue.reclaimingWater(body))) {
            shortages.remove("water_bucket");
        }
        if (shortages.equals(previousShortages)) {
            return;
        }
        long now = body.level().getGameTime();
        if (shortages.isEmpty()) {
            refresh(body, null);
        } else {
            String message = message(shortages);
            EventQueue.Entry update = NumenEvents.entry(body.level().getServer().overworld().getDayTime(),
                    EVENT, shortages, message, System.currentTimeMillis(), false);
            if (!refresh(body, update) && shouldEmit(previousShortages, shortages, lastNotified, now, REEMIT_COOLDOWN_TICKS)) {
                events.emit(body, EVENT, shortages, message, false);
                for (String key : shortages.keySet()) {
                    lastNotified.put(key, now);
                }
            }
        }
        previousShortages = Map.copyOf(shortages);
    }

    private static boolean refresh(NumenPlayer body, EventQueue.Entry update) {
        return CompanionLoops.get(body.getUUID()).map(loop -> {
            EventQueue queue = loop.inbox();
            return ((SupplyInbox) (Object) queue).strata$refreshNotice(EVENT,update);
        }).orElse(false);
    }

    static boolean shouldEmit(Map<String, String> previous, Map<String, String> current,
                              Map<String, Long> lastNotified, long now, long cooldownTicks) {
        if (current.isEmpty()) {
            return false;
        }
        if (previous == null) {
            return true;
        }
        for (var entry : current.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            String prev = previous.get(key);
            boolean worsened = "missing".equals(value) && !"missing".equals(prev);
            boolean isNew = prev == null;
            if (worsened) {
                return true;
            }
            if (isNew) {
                Long last = lastNotified.get(key);
                if (last == null || now - last >= cooldownTicks) {
                    return true;
                }
            }
        }
        return false;
    }

    static Map<String, String> shortages(List<ItemStack> carried, List<ItemStack> equipped) {
        return shortages(carried, equipped, null);
    }

    static Map<String, String> shortages(List<ItemStack> carried, List<ItemStack> equipped,
                                         Map<String, String> previous) {
        var durability = new EnumMap<Gear, Long>(Gear.class);
        Map<String, String> extras = new LinkedHashMap<>();
        double foodReserve = 0;
        int freeSlots = 0;
        boolean waterBucket = false;
        for (ItemStack stack : carried) {
            if (stack.isEmpty()) {
                freeSlots++;
            } else {
                addDurability(durability, extras, stack);
                foodReserve += SurvivalFood.reservePoints(stack);
                waterBucket |= stack.is(Items.WATER_BUCKET);
            }
        }
        equipped.forEach(stack -> addDurability(durability, extras, stack));

        Map<String, String> shortages = new LinkedHashMap<>();
        boolean wasFoodShort = previous != null && previous.containsKey("food_reserve");
        double foodThreshold = wasFoodShort ? CLEAR_FOOD_RESERVE : MIN_FOOD_RESERVE;
        if (foodReserve < foodThreshold) {
            shortages.put("food_reserve", foodReserve == 0 ? "missing" : "low");
        }
        if (!waterBucket) {
            shortages.put("water_bucket", "missing");
        }
        if (carried.stream().anyMatch(stack -> stack.is(Items.ELYTRA))
                || equipped.stream().anyMatch(stack -> stack.is(Items.ELYTRA))) {
            int rockets = java.util.stream.Stream.concat(carried.stream(), equipped.stream())
                    .filter(stack -> stack.is(Items.FIREWORK_ROCKET)).mapToInt(ItemStack::getCount).sum();
            if (rockets < MIN_ROCKETS) {
                shortages.put("firework_rockets", rockets == 0 ? "missing" : Integer.toString(rockets));
            }
        }
        for (Gear gear : Gear.values()) {
            long remaining = durability.getOrDefault(gear, 0L);
            if (remaining < gear.minimum) {
                shortages.put(gear.name().toLowerCase(Locale.ROOT) + "_durability",
                        remaining == 0 ? "missing" : Long.toString(remaining));
            }
        }
        shortages.putAll(extras);
        boolean wasSlotShort = previous != null && previous.containsKey("free_slots");
        int slotThreshold = wasSlotShort ? CLEAR_FREE_SLOTS : LOW_FREE_SLOTS;
        if (freeSlots <= slotThreshold) {
            shortages.put("free_slots", Integer.toString(freeSlots));
        }
        return shortages;
    }

    static String message(Map<String, String> shortages) {
        List<String> worn = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        shortages.forEach((key, value) -> {
            String name = switch (key) {
                case "food_reserve" -> "food";
                case "leggings_durability" -> "legging";
                default -> key.replaceFirst("_durability$", "").replace('_', ' ');
            };
            if ("missing".equals(value)) {
                missing.add(name);
            } else if (key.endsWith("_durability")) {
                for (String remaining : value.split(",")) {
                    worn.add(name + " (" + remaining + ")");
                }
            }
        });
        StringBuilder result = new StringBuilder();
        if (!worn.isEmpty()) result.append("Low durability: ").append(String.join(", ", worn)).append(". ");
        if ("low".equals(shortages.get("food_reserve"))) result.append("Low food reserve. ");
        String rockets = shortages.get("firework_rockets");
        if (rockets != null && !"missing".equals(rockets)) {
            result.append("Low firework rockets (").append(rockets).append("/").append(MIN_ROCKETS).append("). ");
        }
        if (!missing.isEmpty()) result.append("Missing ").append(String.join(", ", missing)).append(". ");
        if (shortages.containsKey("free_slots")) {
            result.append("Free slots: ").append(shortages.get("free_slots")).append(". Organize your inventory when safe. ");
        }
        if (!worn.isEmpty() || !missing.isEmpty() || shortages.containsKey("food_reserve") || rockets != null) {
            result.append("Restock or repair when safe.");
        }
        return result.toString().stripTrailing();
    }

    private static void addDurability(Map<Gear, Long> durability, Map<String, String> extras, ItemStack stack) {
        long remaining = (long) GearDurability.usable(stack) * stack.getCount();
        if (remaining == 0 && !GearDurability.reserved(stack)) {
            return;
        }
        for (Gear gear : Gear.values()) {
            if (gear.matches(stack)) {
                // A healthy tool or spare is sufficient regardless of its material tier.
                long usable = remaining*10 >= stack.getMaxDamage() ? Math.max(remaining,gear.minimum) : remaining;
                durability.merge(gear, usable, Long::sum);
                return;
            }
        }
        if (stack.isDamageableItem() && remaining * 10 < stack.getMaxDamage()) {
            var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            String name = ("minecraft".equals(id.getNamespace()) ? id.getPath() : id.toString())
                    .replaceAll("[^a-z0-9_]", "_");
            extras.merge(name + "_durability", remaining + "/" + stack.getMaxDamage(), (a, b) -> a + "," + b);
        }
    }

    private enum Gear {
        HELMET(ItemTags.HEAD_ARMOR, 30),
        CHESTPLATE(ItemTags.CHEST_ARMOR, 30),
        LEGGINGS(ItemTags.LEG_ARMOR, 30),
        BOOTS(ItemTags.FOOT_ARMOR, 30),
        AXE(ItemTags.AXES, 30),
        SWORD(ItemTags.SWORDS, 30),
        SHIELD(null, 30),
        PICKAXE(ItemTags.PICKAXES, 500);

        private final TagKey<Item> tag;
        private final int minimum;

        Gear(TagKey<Item> tag, int minimum) {
            this.tag = tag;
            this.minimum = minimum;
        }

        boolean matches(ItemStack stack) {
            return this == SHIELD ? stack.is(Items.SHIELD) : stack.is(tag);
        }
    }
}
