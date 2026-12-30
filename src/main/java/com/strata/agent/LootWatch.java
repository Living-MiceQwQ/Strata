package com.strata.agent;

import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.Permission;
import com.dwinovo.numen.api.permission.PlacedBlocks;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import com.strata.tactics.CombatEngagement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.storage.loot.*;
import net.minecraft.world.level.storage.loot.parameters.*;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

/** Server thread only. Never enumerate live loot slots, including through a combined storage capability. */
public final class LootWatch {
    private static final String EVENT = "strata_loot_nearby";
    private static NumenApi events;
    private static final Properties TABLES = new Properties();
    private static final Map<LootTable,Optional<LootTable>> verified = new WeakHashMap<>();
    private static final Map<ServerLevel,LinkedHashMap<Discovery,Boolean>> history = new WeakHashMap<>();
    private record Discovery(UUID agent, BlockPos pos, String source, long seed) {}
    private long next;

    public static void register(NumenApi api) {
        try (var stream = LootWatch.class.getResourceAsStream("/strata/chests.properties")) {
            TABLES.load(stream);
        } catch (java.io.IOException e) { throw new IllegalStateException(e); }
        api.registerEventType(EVENT,false);
        events = api;
    }

    public static void removed(ServerLevel level,BlockPos pos) {
        var seen=history.get(level);
        if (seen!=null) seen.keySet().removeIf(k -> k.pos.equals(pos));
    }

    private static boolean eligible(NumenPlayer body, ChestBlockEntity box) {
        var key = box.getLootTable();
        var state = box.getBlockState();
        var pos = box.getBlockPos();
        if (key == null || !key.identifier().getNamespace().equals("minecraft")
                || !TABLES.containsKey(key.identifier().getPath()) || !state.is(Blocks.CHEST)
                || !body.level().mayInteract(body,pos) || PlacedBlocks.of(body.level()).isPlaced(pos,state) || box.hasCustomName()
                || !Permission.judge(body,Action.useBlock(pos,state)).allowed()) return false;
        var hit = body.level().clip(new ClipContext(body.getEyePosition(),Vec3.atCenterOf(pos),
                ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,body));
        return hit.getType()==net.minecraft.world.phys.HitResult.Type.BLOCK && hit.getBlockPos().equals(pos);
    }

    // Parse only audited, standalone vanilla resources. Never execute pack edits or map generators.
    private static Optional<LootTable> table(ServerLevel level, ChestBlockEntity box) {
        var key = box.getLootTable();
        var current = level.getServer().reloadableRegistries().getLootTable(key);
        return verified.computeIfAbsent(current, actual -> {
            try {
                var name = key.identifier();
                var resource = level.getServer().getResourceManager().getResourceOrThrow(
                        name.withPath("loot_table/" + name.getPath() + ".json"));
                try (var stream = resource.open()) {
                    byte[] raw = stream.readNBytes(262144);
                    String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw));
                    if (raw.length == 262144 || !hash.equals(TABLES.getProperty(name.getPath()))) return Optional.empty();
                    var ops = level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
                    var parsed = LootTable.DIRECT_CODEC.parse(ops,JsonParser.parseString(new String(raw,StandardCharsets.UTF_8))).getOrThrow();
                    if (LootTable.DIRECT_CODEC.encodeStart(ops,actual).getOrThrow()
                            .equals(LootTable.DIRECT_CODEC.encodeStart(ops,parsed).getOrThrow())) return Optional.of(parsed);
                }
            } catch (Exception ignored) { /* unknown is safer than touching the live inventory */ }
            return Optional.empty();
        });
    }

    private static List<String> preview(NumenPlayer body, ChestBlockEntity box) {
        var unknown = List.of("Unopened. Contents unknown until opened.");
        if (box.getLootTableSeed() == 0) return unknown;
        try {
            var table = table(body.level(),box);
            if (table.isEmpty()) return unknown;
            var temp = new SimpleContainer(27);
            var params = new LootParams.Builder(body.level()).withLuck(body.getLuck())
                    .withParameter(LootContextParams.ORIGIN,Vec3.atCenterOf(box.getBlockPos()))
                    .withParameter(LootContextParams.THIS_ENTITY,body).create(LootContextParamSets.CHEST);
            table.get().fill(temp,params,box.getLootTableSeed());
            var counts = new TreeMap<String,Integer>();
            for (int i=0;i<27;i++) {
                var item = temp.getItem(i);
                if (item.isEmpty()) continue;
                String id = BuiltInRegistries.ITEM.getKey(item.getItem()).toString();
                if (item.isDamaged()) id += " damage=" + item.getDamageValue();
                var potion = item.get(DataComponents.POTION_CONTENTS);
                if (potion != null && potion.potion().isPresent()) id += " " + potion.potion().get().getRegisteredName();
                var ench = item.getOrDefault(DataComponents.STORED_ENCHANTMENTS,item.getEnchantments());
                for (var e : ench.keySet()) id += " " + e.getRegisteredName() + "=" + ench.getLevel(e);
                counts.merge(id,item.getCount(),Integer::sum);
            }
            if (counts.isEmpty()) return List.of("Estimated empty");
            return counts.entrySet().stream().map(e -> "Estimated " + e.getKey() + " x" + e.getValue()).toList();
        } catch (RuntimeException ignored) { return unknown; }
    }

    private static BlockPos other(ChestBlockEntity box) {
        var state = box.getBlockState();
        return state.getValue(ChestBlock.TYPE) == ChestType.SINGLE ? null
                : box.getBlockPos().relative(ChestBlock.getConnectedDirection(state));
    }

    /** null delegates ordinary storage reads to Numen. */
    public static List<String> scan(NumenPlayer body, BlockPos pos) {
        var level = body.level();
        if (!level.hasChunkAt(pos)) throw new ApiError(ErrorKind.NOT_FOUND,"Chunk not loaded",null);
        var be = level.getBlockEntity(pos);
        if (be instanceof ChestBlockEntity box) {
            if (!Permission.judge(body,Action.useBlock(pos,box.getBlockState())).allowed())
                throw new ApiError(ErrorKind.DENIED,"Storage access denied",null);
            var pair = other(box);
            if (box.getLootTable()!=null) {
                if (body.distanceToSqr(Vec3.atCenterOf(pos)) <= 144 && eligible(body,box)) return preview(body,box);
                throw new ApiError(ErrorKind.FAILED,"Unopened storage unavailable",null);
            }
            if (pair != null && (!level.hasChunkAt(pair) || !(level.getBlockEntity(pair) instanceof ChestBlockEntity half)
                    || !Permission.judge(body,Action.useBlock(pair,half.getBlockState())).allowed() || half.getLootTable()!=null)) return List.of("Paired storage not inspected. Check each half separately.");
        }
        if (be instanceof RandomizableContainerBlockEntity loot && loot.getLootTable()!=null)
            return List.of("Unopened. Contents unknown until opened.");
        return null;
    }

    public static void tick(NumenPlayer body) {
        if (events == null || !EventTypes.isRegistered(EVENT) || !body.isAlive() || body.isSpectator()) return;
        var watch = body.state(LootWatch.class,LootWatch::new);
        var level = body.level();
        long tick = level.getGameTime();
        if (tick < watch.next) return;
        watch.next = tick+20;
        if (body.hurtTime>0 || com.strata.body.BodySchedule.of(body).combat()
                || com.strata.body.BodySchedule.of(body).emergency() || !CombatEngagement.of(body).activeTarget().isEmpty()) return;
        var seen = history.computeIfAbsent(level,k -> new LinkedHashMap<>());
        var nearby = new ArrayList<ChestBlockEntity>();
        var origin = body.blockPosition();
        for (int x=(origin.getX()-12)>>4; x<=((origin.getX()+12)>>4); x++)
            for (int z=(origin.getZ()-12)>>4; z<=((origin.getZ()+12)>>4); z++) {
                var chunk = level.getChunkSource().getChunkNow(x,z);
                if (chunk == null) continue;
                for (var be : chunk.getBlockEntities().values()) {
                    if (be instanceof ChestBlockEntity box && box.getLootTable()!=null
                            && body.distanceToSqr(Vec3.atCenterOf(box.getBlockPos()))<=144) nearby.add(box);
                }
            }
        nearby.sort(Comparator.comparingDouble(b -> b.getBlockPos().distSqr(origin)));
        var reports = new LinkedHashMap<BlockPos,List<String>>();
        var extra = new HashSet<BlockPos>();
        for (var box : nearby) {
            var pos = box.getBlockPos();
            var source = box.getLootTable().identifier().getPath();
            var key = new Discovery(body.getUUID(),pos,source,box.getLootTableSeed());
            if (seen.containsKey(key) || !eligible(body,box)) continue;
            var pair = other(box);
            var anchor = pair!=null && pair.compareTo(pos)<0 ? pair : pos;
            if (!reports.containsKey(anchor) && reports.size()>=2) { extra.add(anchor); continue; }
            reports.computeIfAbsent(anchor,k -> new ArrayList<>()).add(pos.toShortString() + " " + source
                    + " " + String.join(", ",preview(body,box)));
            seen.put(key,true);
            if (seen.size()>4096) seen.pollFirstEntry();
        }
        if (!reports.isEmpty()) {
            String text = "Nearby unopened likely structure loot in " + level.dimension().identifier()
                    + ". Use numen.inv.fetch only if needed. " + String.join(" | ",reports.values().stream().flatMap(List::stream).toList())
                    + (extra.isEmpty() ? "" : " Also nearby: "+extra.size()+" more.");
            events.emit(body,EVENT,Map.of("count",String.valueOf(reports.size())),text,false);
            com.strata.StrataMod.LOG.debug("[strata-loot] {}",text);
        }
    }
}
