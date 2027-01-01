package com.strata.mixin;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.Dispatcher;
import com.dwinovo.numen.script.ApiReply;
import com.google.gson.JsonObject;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.strata.api.PlanApi;
import org.spongepowered.asm.mixin.Mixin;
import java.util.UUID;
import com.strata.navigation.WalkLimits;
import com.dwinovo.numen.script.Invocation;
import com.dwinovo.numen.script.ScriptRun;
import com.dwinovo.numen.api.task.CompanionTickDispatcher;
import com.strata.api.InFlight;
import com.strata.api.Observation;
import java.util.function.Consumer;

@Mixin(value = Dispatcher.class, remap = false)
abstract class PlanDispatchMixin {
    @WrapMethod(method="invocation")
    private static Invocation strata$limits(ScriptRun.Call call,Operation<Invocation> original) {
        if ("numen.scan.blocks".equals(call.function())) {
            try { return original.call(call); }
            catch (com.dwinovo.numen.script.ApiError error) {
                throw new com.dwinovo.numen.script.ApiError(com.dwinovo.numen.script.ErrorKind.BAD_ARGUMENT,
                        "Check IDs and options. Use numen.scan.blocks({'stone','chest'},{radius=16})",null);
            }
        }
        if (!"strata.move.travel".equals(call.function())) return original.call(call);
        boolean positional=call.args().size()==3;
        if (!positional && (call.options()==null || !call.options().containsKey("y_range"))) return original.call(call);
        var band=WalkLimits.read(positional ? call.args().get(2) : call.options());
        var raw=new ScriptRun.Call(call.line(),call.group(),call.name(),
                positional?call.args().subList(0,2):call.args(),java.util.Map.of());
        var invocation=original.call(raw);
        invocation.args().add("_strata_band",band.encode());
        return invocation;
    }

    // The native Where codec normalizes to coordinates, losing observation metadata.
    // Preserve only the two source fields across the transport boundary.
    @org.spongepowered.asm.mixin.injection.Inject(method="invocation", at=@org.spongepowered.asm.mixin.injection.At("RETURN"))
    private static void strata$source(com.dwinovo.numen.script.ScriptRun.Call call,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<com.dwinovo.numen.script.Invocation> ci) {
        var invocation = ci.getReturnValue();
        if (!Observation.positional(invocation.function()) || call.args().isEmpty()) return;
        var source = Observation.source(call.args().getFirst());
        if (source.size() > 0) invocation.args().add("_strata_source",source);
    }

    @WrapMethod(method = "serve")
    private static void strata$detach(String function, JsonObject args, NumenPlayer body, UUID companion,
            String id, Consumer<String> reply, Operation<Void> original) {
        if (body != null && (!body.isAlive() || body.isRemoved() || com.strata.api.ChildPrograms.invalid(body))) {
            reply.accept(ApiReply.error(com.dwinovo.numen.script.ErrorKind.INTERRUPTED,
                    "Body left, died or lost its controller. Discard this program.", null, null).toString());
            return;
        }
        boolean readOnly = com.strata.agent.ReadOnlyLua.isReadOnlyCallId(id);
        if (readOnly && !com.strata.agent.ReadOnlyLua.isAllowed(function)) {
            reply.accept(ApiReply.error(com.dwinovo.numen.script.ErrorKind.FAILED,
                    "Body busy with active program; only read-only queries are allowed concurrently: "
                            + com.strata.api.WorkLuaEntries.helpName(function),
                    "Wait for completion or cancel via control before calling "
                            + com.strata.api.WorkLuaEntries.helpName(function), null).toString());
            return;
        }
        if (body!=null && !readOnly && com.strata.agent.ProgramControl.of(body).blocked()) {
            reply.accept(ApiReply.error(com.dwinovo.numen.script.ErrorKind.INTERRUPTED,
                    "Program stopped or parked", "Resume via control before starting work",null).toString());
            return;
        }
        boolean detached = body != null && PlanApi.of(body).consume(id);
        if (detached && !InFlight.supports(function)) {
            String publicName = com.strata.api.WorkLuaEntries.helpName(function);
            reply.accept(ApiReply.error(com.dwinovo.numen.script.ErrorKind.BAD_ARGUMENT,
                    "not_detachable: " + publicName + " (supported: " + InFlight.publicJobs() + ")",
                    "Use a direct call for this operation.", null).toString());
            return;
        }
        if (body != null && Observation.positional(function)) {
            if (Observation.of(body).stale(body,args)) {
                    reply.accept(ApiReply.error(com.dwinovo.numen.script.ErrorKind.BAD_ARGUMENT,
                        "Stale target. Current dimension " + body.level().dimension().identifier()
                                + " at " + body.blockPosition().toShortString(), "Refresh the observation before moving", null).toString());
                return;
            }
            args.remove("_strata_source");
            if (body.isSleeping() && function.equals("strata.move.travel")) {
                    var reason = new JsonObject();
                reason.addProperty("sleeping",true);
                reply.accept(ApiReply.error(com.dwinovo.numen.script.ErrorKind.FAILED, "sleeping: cannot travel",
                        "Wait for woke, or use numen.use.wake() first", reason).toString());
                return;
            }
        }
        if (body != null && (function.startsWith("numen.locate.") || function.equals("numen.scan.block")
                || function.equals("numen.scan.blocks") || function.equals("numen.scan.entities"))) {
            Consumer<String> target = reply;
            if (function.equals("numen.scan.entities")) {
                double requested = args.has("radius") && args.get("radius").isJsonPrimitive()
                        ? args.get("radius").getAsDouble() : 24.0;
                int simBlocks = body.level().getServer() == null ? 128
                        : body.level().getServer().getPlayerList().getSimulationDistance() * 16;
                if (requested > 256.0 || requested > simBlocks) {
                    String note = requested > 256.0
                            ? "Entity scan radius clamped from " + (int) Math.round(requested)
                                    + " to 256 (loaded chunks only; server simulation distance ~"
                                    + simBlocks + " blocks). Entities beyond loaded chunks are not visible."
                            : "Entity scan covers loaded chunks only (server simulation distance ~"
                                    + simBlocks + " blocks). Entities beyond loaded chunks may not be visible.";
                    target = raw -> {
                        var json = com.google.gson.JsonParser.parseString(raw).getAsJsonObject();
                        reply.accept(json.has("value") ? ApiReply.withStderr(json, note).toString() : raw);
                    };
                }
            }
            original.call(function,args,body,companion,id,Observation.of(body).capture(body,target));
            return;
        }
        if (body != null && (function.equals("numen.use.sleep") || function.equals("numen.use.wake")
                || function.equals("numen.status.self"))) {
            Consumer<String> output = function.equals("numen.status.self") ? Observation.of(body).capture(body,reply) : reply;
            original.call(function, args, body, companion, id, (Consumer<String>) raw -> {
                var json = com.google.gson.JsonParser.parseString(raw).getAsJsonObject();
                var value = json.has("value") ? json.get("value") : json.get("error");
                if (value != null && value.isJsonObject()) {
                    var result = value.getAsJsonObject();
                    if (result.has("data") && result.get("data").isJsonObject()) result = result.getAsJsonObject("data");
                    result.addProperty("sleeping",body.isSleeping());
                    if ("numen.status.self".equals(function)) {
                        var activeTask = CompanionTickDispatcher.currentTaskFor(body.getUUID());
                        result.addProperty("game_mode", body.gameMode.getGameModeForPlayer().getName());
                        result.addProperty("max_hp", body.getMaxHealth());
                        result.addProperty("armor", body.getArmorValue());
                        result.addProperty("mainhand", body.getMainHandItem().isEmpty() ? ""
                                : net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(body.getMainHandItem().getItem()).toString());
                        result.addProperty("offhand", body.getOffhandItem().isEmpty() ? ""
                                : net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(body.getOffhandItem().getItem()).toString());
                        result.addProperty("task", activeTask == null ? "" : activeTask.getToolName());
                        result.addProperty("storage_free",body.getInventory().getNonEquipmentItems().stream()
                                .filter(net.minecraft.world.item.ItemStack::isEmpty).count());
                        result.addProperty("can_eat",body.canEat(false));
                        var worn = new JsonObject();
                        for (var gear : java.util.List.of(net.minecraft.world.entity.EquipmentSlot.HEAD,
                                net.minecraft.world.entity.EquipmentSlot.CHEST,net.minecraft.world.entity.EquipmentSlot.LEGS,
                                net.minecraft.world.entity.EquipmentSlot.FEET,net.minecraft.world.entity.EquipmentSlot.OFFHAND)) {
                            var stack = body.getItemBySlot(gear);
                            if (!stack.isEmpty()) worn.addProperty(gear.getName(),
                                    net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
                        }
                        result.add("equipped",worn);
                    }
                    var config = body.getRespawnConfig();
                    if (config != null) {
                        var location = config.respawnData();
                        result.addProperty("respawn_dimension",location.dimension().identifier().toString());
                        result.addProperty("respawn_position",location.pos().toShortString());
                    }
                    if (result.has("bed") && result.get("bed").isJsonObject()) {
                        var bed = result.getAsJsonObject("bed");
                        result.addProperty("spawn_at_bed",config != null
                                && config.respawnData().dimension() == body.level().dimension()
                                && config.respawnData().pos().equals(new net.minecraft.core.BlockPos(
                                    bed.get("x").getAsInt(),bed.get("y").getAsInt(),bed.get("z").getAsInt())));
                    }
                }
                output.accept(json.toString());
            });
            return;
        }
        if (body != null && function.equals("numen.inv.craft")) {
            original.call(function,args,body,companion,id,(Consumer<String>) raw -> {
                var value = com.google.gson.JsonParser.parseString(raw).getAsJsonObject().get("value");
                if (value != null && value.isJsonObject() && value.getAsJsonObject().has("observed"))
                    com.strata.agent.ActionEffects.record(id,"call"+id.substring(id.lastIndexOf('#')+1),
                            value.getAsJsonObject().getAsJsonObject("observed"));
                reply.accept(raw);
            });
            return;
        }
        if (body != null && !readOnly) {
            String preflightError = com.strata.agent.ActionPreflight.check(function, args, body);
            if (preflightError != null) {
                reply.accept(preflightError);
                return;
            }
        }
        if (body == null || !InFlight.supports(function)) {
            original.call(function, args, body, companion, id, reply);
            return;
        }
        var slot = body.state(InFlight.class, InFlight::new);
        var prior = slot.match(body, function, args, companion);
        Consumer<String> accepted = raw -> {
            var parsed = ApiReply.parse(raw);
            if (parsed.job() == null) {
                reply.accept(raw);
                return;
            }
            var task = CompanionTickDispatcher.currentTaskFor(body.getUUID());
            if (task != null && task.publicId().equals(parsed.job())) {
                slot.remember(body, task, function, args, companion);
                com.strata.api.ChildPrograms.accepted(body.getUUID(), task);
                com.strata.StrataMod.LOG.info("[strata-job] body={} task={} fn={} detached={} reused={} tick={}",
                        body.getUUID(),task.publicId(),function,detached,prior != null,body.level().getGameTime());
            }
            if (!detached) {
                reply.accept(raw);
                return;
            }
            PlanApi.of(body).accepted(body);
            var receipt = new JsonObject();
            receipt.addProperty("task_id", parsed.job());
            receipt.addProperty("effect", "pending");
            receipt.addProperty("status","running");
            reply.accept(ApiReply.value(receipt).toString());
        };
        if (prior != null) {
            accepted.accept(ApiReply.job(prior).toString());
            return;
        }
        if (slot.stillOccupied(body, function, args, companion)) {
            var data=new JsonObject();
            data.addProperty("status","failed");
            data.addProperty("reason","occupied_by_self");
            data.addProperty("completed",0);
            data.addProperty("requested",1);
            reply.accept(ApiReply.error(com.dwinovo.numen.script.ErrorKind.FAILED,
                    "Self still occupies the requested cell (0/1 completed)", "Move clear before retrying",data).toString());
            return;
        }
        if (function.equals("strata.move.travel") && args.has("_strata_band")) {
            var nativeArgs=args.deepCopy();
            var band=nativeArgs.remove("_strata_band").getAsJsonObject();
            var range=new WalkLimits(band.get("min").getAsInt(),band.get("max").getAsInt());
            if (!range.contains(body.getBlockY()) || body.isPassenger()) {
                var data = new JsonObject();
                data.addProperty("reason", "left_y_range");
                data.addProperty("current_y", body.getBlockY());
                data.addProperty("min_y", range.min());
                data.addProperty("max_y", range.max());
                reply.accept(ApiReply.error(com.dwinovo.numen.script.ErrorKind.BAD_ARGUMENT,
                        "left_y_range: y_range requires starting on foot inside [" + range.min() + ", " + range.max()
                                + "], got y=" + body.getBlockY(),
                        null, data).toString());
                return;
            }
            WalkLimits.apply(range,() -> original.call(function,nativeArgs,body,companion,id,accepted));
        } else original.call(function, args, body, companion, id, accepted);
    }
}
