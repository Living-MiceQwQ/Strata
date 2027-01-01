package com.strata.api;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.google.gson.*;
import com.dwinovo.numen.api.sdk.EntityLabel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.tags.BlockTags;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;

/** Tag observed coordinates, never infer a dimension for handwritten coordinates. */
public final class Observation {
    private Object level;
    private String epoch;

    public String epoch() { return epoch; }

    public static Observation of(NumenPlayer body) {
        var state = body.state(Observation.class, Observation::new);
        if (body.level() != state.level) {
            state.level = body.level();
            state.epoch = java.util.UUID.randomUUID().toString().substring(0,8);
        }
        return state;
    }

    public static boolean positional(String name) {
        return switch (name) {
            case "strata.move.travel","numen.use.block","numen.build.place","numen.work.dig","numen.use.hit" -> true;
            default -> false;
        };
    }

    public static JsonObject source(Object argument) {
        return source(argument,0);
    }

    private static JsonObject source(Object argument, int depth) {
        var source = new JsonObject();
        if (depth > 4) return source;
        if (argument instanceof java.util.List<?> list) {
            var stamps = new java.util.LinkedHashSet<JsonObject>();
            for (var item : list) {
                var stamp = source(item,depth+1);
                if (stamp.size() > 0) stamps.add(stamp);
            }
            if (!stamps.isEmpty()) {
                var values = new JsonArray();
                stamps.forEach(values::add);
                source.add("sources",values);
            }
        } else if (argument instanceof java.util.Map<?,?> map) {
            for (String name : java.util.List.of("dimension","observed_epoch")) {
                if (map.get(name) instanceof String text) source.addProperty(name,text);
            }
            if (source.size()==0 && map.get("pos") instanceof java.util.Map<?,?> p) {
                for (String name : java.util.List.of("dimension","observed_epoch"))
                    if (p.get(name) instanceof String text) source.addProperty(name,text);
            }
        }
        return source;
    }

    public static boolean stale(JsonElement value,String dimension,String epoch,int depth) {
        if (depth > 6 || value == null) return false;
        if (value.isJsonArray()) {
            for (var child : value.getAsJsonArray()) if (stale(child,dimension,epoch,depth+1)) return true;
        } else if (value.isJsonObject()) {
            var obj = value.getAsJsonObject();
            if (obj.has("dimension") && obj.get("dimension").isJsonPrimitive()
                    && !dimension.equals(obj.get("dimension").getAsString())) return true;
            if (obj.has("observed_epoch") && obj.get("observed_epoch").isJsonPrimitive()
                    && !epoch.equals(obj.get("observed_epoch").getAsString())) return true;
            for (var child : obj.entrySet()) if (stale(child.getValue(),dimension,epoch,depth+1)) return true;
        }
        return false;
    }

    public boolean stale(NumenPlayer body,JsonObject args) {
        return stale(args,body.level().dimension().identifier().toString(),epoch,0);
    }

    public java.util.function.Consumer<String> capture(NumenPlayer body,java.util.function.Consumer<String> reply) {
        String origin = body.level().dimension().identifier().toString();
        String stamp = epoch;
        return raw -> {
            var json = JsonParser.parseString(raw).getAsJsonObject();
            var value = json.get("value");
            if (value != null && value.isJsonArray()) {
                var items=value.getAsJsonArray();
                for (var item : items) mark(item,origin,stamp,body);
                threats(items,body);
                var sorted = sortClustersNearestFirst(items, body);
                if (sorted != items) json.add("value", sorted);
            } else mark(value,origin,stamp,body);
            reply.accept(json.toString());
        };
    }

    private static void threats(JsonArray items,NumenPlayer body) {
        var labels=new java.util.HashMap<String,JsonObject>();
        for (var v:items) if (v.isJsonObject() && v.getAsJsonObject().has("category") && v.getAsJsonObject().has("id")) {
            var row=v.getAsJsonObject();
            labels.put(row.get("id").getAsString(),row);
        }
        if (labels.isEmpty()) return;
        var mobs=body.level().getEntitiesOfClass(Mob.class,body.getBoundingBox().inflate(64),
                m -> labels.containsKey(EntityLabel.of(m)));
        int near=0;
        var enemies=new java.util.ArrayList<Mob>();
        for (var mob:mobs) {
            var row=labels.get(EntityLabel.of(mob));
            var target=com.strata.tactics.AutomaticThreats.targetOf(mob);
            String id=target==null?"none":target==body?"self":EntityLabel.of(target);
            row.addProperty("target",id.equals("self") || id.equals("none") || labels.containsKey(id)?id:"unknown");
            if (target==body || row.get("category").getAsString().equals("hostile")) {
                enemies.add(mob);
                if (mob.distanceToSqr(body)<=16) near++;
            }
        }
        for (var row:labels.values()) {
            row.addProperty("nearby_threats",near);
            if (!row.has("target")) row.addProperty("target","unknown");
        }
        if (mobs.size()<=128) for (var mob:mobs) {
            int count=0;
            for (var other:enemies) if (other!=mob && mob.distanceToSqr(other)<=64) count++;
            labels.get(EntityLabel.of(mob)).addProperty("hostiles_within_8",count);
        }
    }

    private static double distance(NumenPlayer body,JsonObject p) {
        return body.distanceToSqr(p.get("x").getAsDouble()+.5,p.get("y").getAsDouble()+.5,p.get("z").getAsDouble()+.5);
    }

    static JsonArray sortClustersNearestFirst(JsonArray items, NumenPlayer body) {
        if (items.size() <= 1) return items;
        var pos = body.blockPosition();
        return sortClustersNearestFirst(items, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    static JsonArray sortClustersNearestFirst(JsonArray items, double bx, double by, double bz) {
        if (items.size() <= 1) return items;
        var list = new java.util.ArrayList<JsonObject>(items.size());
        for (var el : items) {
            if (!el.isJsonObject()) return items;
            var obj = el.getAsJsonObject();
            if (!obj.has("blocks") || !obj.has("nearest") || !obj.get("nearest").isJsonObject()) return items;
            var n = obj.getAsJsonObject("nearest");
            if (!n.has("pos") || !n.get("pos").isJsonObject()) return items;
            list.add(obj);
        }
        list.sort(java.util.Comparator.comparingDouble(obj -> {
            var p = obj.getAsJsonObject("nearest").getAsJsonObject("pos");
            double dx = p.get("x").getAsDouble() + 0.5 - bx;
            double dy = p.get("y").getAsDouble() + 0.5 - by;
            double dz = p.get("z").getAsDouble() + 0.5 - bz;
            return dx * dx + dy * dy + dz * dz;
        }));
        var out = new JsonArray();
        for (var obj : list) out.add(obj);
        return out;
    }

    static boolean isFluidName(String name) {
        return "minecraft:water".equals(name) || "water".equals(name)
                || "minecraft:lava".equals(name) || "lava".equals(name);
    }

    private static void wood(NumenPlayer body,JsonObject b,JsonObject p) {
        var cell=new BlockPos(p.get("x").getAsInt(),p.get("y").getAsInt(),p.get("z").getAsInt());
        var level=body.level();
        if (!level.hasChunkAt(cell) || !level.getBlockState(cell).is(BlockTags.LOGS)) return;
        boolean canopy=false,built=false,attached=false;
        for (var face:Direction.values()) {
            var neighbor=cell.relative(face);
            if (!level.hasChunkAt(neighbor)) continue;
            var state=level.getBlockState(neighbor);
            canopy |= state.is(BlockTags.LEAVES);
            built |= state.is(BlockTags.PLANKS) || state.is(BlockTags.STAIRS) || state.is(BlockTags.DOORS)
                    || state.is(Blocks.GLASS) || state.is(Blocks.GLASS_PANE);
            attached |= state.is(Blocks.WALL_TORCH) || state.is(Blocks.TORCH) || state.is(BlockTags.WALL_SIGNS);
        }
        b.addProperty("leaves_adjacent",canopy);
        b.addProperty("structure_adjacent",built);
        b.addProperty("attachment_adjacent",attached);
    }

    private static void mark(JsonElement value,String origin,String stamp,NumenPlayer body) {
        if (value == null || !value.isJsonObject()) return;
        var object = value.getAsJsonObject();
        if (!object.has("dimension")) object.addProperty("dimension",origin);
        object.addProperty("observed_epoch",stamp);
        if (object.has("blocks") && object.get("blocks").isJsonArray()) {
            var counts = new JsonObject();
            var nearest = new JsonObject();
            int sourceCount = 0;
            JsonObject bestOpenSource = null;
            double bestOpenDist = Double.POSITIVE_INFINITY;
            JsonObject bestAnySource = null;
            double bestAnyDist = Double.POSITIVE_INFINITY;
            var level = body.level();
            for (var block : object.getAsJsonArray("blocks")) {
                mark(block,origin,stamp,body);
                if (!block.isJsonObject() || !block.getAsJsonObject().has("name")) continue;
                var b = block.getAsJsonObject();
                var name = b.get("name").getAsString();
                counts.addProperty(name, counts.has(name) ? counts.get(name).getAsInt()+1 : 1);
                if (b.has("pos")) {
                    var p=b.getAsJsonObject("pos");
                    double d = distance(body, p);
                    if (!nearest.has(name) || d<distance(body,nearest.getAsJsonObject(name))) nearest.add(name,p);
                    if (name.contains("log") || name.contains("stem") || name.contains("wood")) wood(body,b,p);
                    if (isFluidName(name)) {
                        var cell = new BlockPos(p.get("x").getAsInt(), p.get("y").getAsInt(), p.get("z").getAsInt());
                        if (level.hasChunkAt(cell) && level.getFluidState(cell).isSource()) {
                            sourceCount++;
                            if (d < bestAnyDist) {
                                bestAnyDist = d;
                                bestAnySource = p;
                            }
                            if (level.getBlockState(cell.above()).isAir() && d < bestOpenDist) {
                                bestOpenDist = d;
                                bestOpenSource = p;
                            }
                        }
                    }
                }
            }
            object.add("counts",counts);
            object.add("nearest_by_id",nearest);
            if (sourceCount > 0) {
                object.addProperty("source_count", sourceCount);
                object.add("source_pos", bestOpenSource != null ? bestOpenSource : bestAnySource);
            }
        }
        if (object.has("pos") && object.get("pos").isJsonObject()) {
            var pos = object.getAsJsonObject("pos");
            pos.addProperty("dimension",object.get("dimension").getAsString());
            pos.addProperty("observed_epoch",stamp);
        }
    }
}
