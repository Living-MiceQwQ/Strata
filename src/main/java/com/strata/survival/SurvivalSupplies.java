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
    private static final int LOW_FREE_SLOTS = 5;
    private static NumenApi events;

    private Map<String, String> previousShortages;

    private SurvivalSupplies() {}

    public static void register(NumenApi numen) {
        numen.registerEventType(EVENT, false);
        events = numen;
    }

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % CHECK_INTERVAL != 0 || events == null || !EventTypes.isRegistered(EVENT)) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player instanceof NumenPlayer body) {
                body.state(SurvivalSupplies.class, SurvivalSupplies::new).check(body);
            }
        }
    }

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
        Map<String, String> shortages = shortages(carried, equipped);
        if (shortages.containsKey("water_bucket") && FireEscapeChain.reclaimingWater(body)) {
            shortages.remove("water_bucket");
        }
        if (shortages.equals(previousShortages)) {
            return;
        }
        if (shortages.isEmpty()) {
            refresh(body, null);
        } else {
            String message = message(shortages);
            EventQueue.Entry update = NumenEvents.entry(body.level().getServer().overworld().getDayTime(),
                    EVENT, shortages, message, System.currentTimeMillis(), false);
            if (!refresh(body, update) && (previousShortages == null
                    || !previousShortages.keySet().containsAll(shortages.keySet()))) {
                events.emit(body, EVENT, shortages, message, false);
            }
        }
        previousShortages = Map.copyOf(shortages);
    }

    private static boolean refresh(NumenPlayer body, EventQueue.Entry update) {
        return CompanionLoops.get(body.getUUID()).map(loop -> {
            EventQueue queue = loop.inbox();
            return ((SupplyInbox) (Object) queue).strata$refreshSupplies(update);
        }).orElse(false);
    }

    static Map<String, String> shortages(List<ItemStack> carried, List<ItemStack> equipped) {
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
        if (foodReserve < MIN_FOOD_RESERVE) {
            shortages.put("food_reserve", foodReserve == 0 ? "missing" : "low");
        }
        if (!waterBucket) {
            shortages.put("water_bucket", "missing");
        }
        for (Gear gear : Gear.values()) {
            long remaining = durability.getOrDefault(gear, 0L);
            if (remaining < gear.minimum) {
                shortages.put(gear.name().toLowerCase(Locale.ROOT) + "_durability",
                        remaining == 0 ? "missing" : Long.toString(remaining));
            }
        }
        shortages.putAll(extras);
        if (freeSlots <= LOW_FREE_SLOTS) {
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
        if (!missing.isEmpty()) result.append("Missing ").append(String.join(", ", missing)).append(". ");
        if (shortages.containsKey("free_slots")) {
            result.append("Free slots: ").append(shortages.get("free_slots")).append(". Organize your inventory when safe. ");
        }
        if (!worn.isEmpty() || !missing.isEmpty() || shortages.containsKey("food_reserve")) {
            result.append("Restock or repair when safe.");
        }
        return result.toString().stripTrailing();
    }

    private static void addDurability(Map<Gear, Long> durability, Map<String, String> extras, ItemStack stack) {
        long remaining = (long) Math.max(0, stack.getMaxDamage() - stack.getDamageValue()) * stack.getCount();
        if (remaining == 0) {
            return;
        }
        for (Gear gear : Gear.values()) {
            if (gear.matches(stack)) {
                durability.merge(gear, remaining, Long::sum);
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
