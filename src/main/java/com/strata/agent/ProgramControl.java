package com.strata.agent;

import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.program.ServerPrograms;
import com.dwinovo.numen.api.task.CompanionTickDispatcher;
import com.dwinovo.numen.api.task.TaskRecord;
import com.google.gson.JsonObject;
import com.strata.api.PlanApi;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

/** All body mutations are serialized on the owning Minecraft server. */
public final class ProgramControl {
    private static final String EVENT="strata_program_finished";
    private static NumenApi events;
    private String active;
    private boolean parked, stopping;
    private String last="";

    public static void register(NumenApi api) {
        events=api;
        api.registerEventType(EVENT,true);
        api.registerEventType("strata_respawn",false);
    }
    public static ProgramControl of(NumenPlayer body) {
        return body.state(ProgramControl.class,ProgramControl::new);
    }
    private record Recovery(Map<net.minecraft.world.entity.EquipmentSlot,net.minecraft.world.item.Item> gear,
                            boolean parked, UUID owner, String death) {}
    private static final Map<net.minecraft.server.MinecraftServer,LinkedHashMap<UUID,Recovery>> recovering = new WeakHashMap<>();
    private String pendingDeath;

    public static void died(NumenPlayer body) {
        var map=recovering.computeIfAbsent(body.level().getServer(),s -> new LinkedHashMap<>());
        map.put(body.getUUID(),new Recovery(com.strata.navigation.RouteAdvice.of(body).choices(),of(body).parked,body.getOwnerUuid(),
                body.level().dimension().identifier()+" "+body.blockPosition().toShortString()));
        if (map.size()>256) map.pollFirstEntry();
    }

    public static void spawned(NumenPlayer body) {
        var map=recovering.get(body.level().getServer());
        if (map==null) return;
        var state=map.remove(body.getUUID());
        if (state==null || !Objects.equals(state.owner,body.getOwnerUuid())) return;
        var control=of(body);
        control.parked=state.parked;
        control.pendingDeath=state.death;
        com.strata.navigation.RouteAdvice.of(body).restore(state.gear);
    }

    public void confirm(NumenPlayer body) {
        if (pendingDeath==null || !body.isAlive() || events==null) return;
        String death = pendingDeath;
        pendingDeath=null;
        events.emit(body,"strata_respawn",Map.of("dimension",body.level().dimension().identifier().toString()),
                "Death at "+death+". Respawn confirmed in "+body.level().dimension().identifier()+" "
                        +body.blockPosition().toShortString()+". Old tasks ended. "+ModelBody.equipmentText(body),false);
    }

    public boolean blocked() { return parked || stopping; }
    public static boolean matches(String id, String active, String task) {
        return !id.isBlank() && (active!=null ? id.equals(active) : id.equals(task));
    }
    public String control(NumenPlayer body,JsonObject args) {
        String action=args.has("action") ? args.get("action").getAsString() : "status";
        var task=CompanionTickDispatcher.currentTaskFor(body.getUUID());
        switch (action) {
            case "status" -> {}
            case "resume" -> parked=false;
            case "park","cancel" -> {
                String id=args.has("id") ? args.get("id").getAsString() : "";
                if ((action.equals("cancel") || !id.isEmpty()) && !matches(id,active,task==null?null:task.publicId()))
                    return ToolOutcome.failure("stale_id. Read control status.");
                parked |= action.equals("park");
                stopping=active!=null;
                StopAttribution.record(body.getUUID(), StopAttribution.Origin.MCP_CONTROL, null);
                PlanApi.of(body).cancel();
                ServerPrograms.stop(body);
                PassiveWaits.of(body).cancel(TaskRecord.StopCause.OWNER);
                CompanionTickDispatcher.stopActive(body,TaskRecord.StopCause.OWNER);
                if (body.containerMenu!=body.inventoryMenu) body.closeContainer();
                if (!body.isUsingItem() && !com.strata.body.BodySchedule.of(body).emergency()
                        && com.strata.tactics.CombatEngagement.of(body).activeTarget().isEmpty())
                    body.controls().releaseAll();
            }
            default -> { return ToolOutcome.failure("Use status, cancel, park or resume."); }
        }
        return ToolOutcome.success("program_id="+Objects.toString(active,"none")+" parked="+parked+" stopping="+stopping
                +" last="+last+" "+ModelBody.describe(body));
    }

    public CompletableFuture<String> run(NumenPlayer body,int seconds,Supplier<CompletableFuture<String>> launch) {
        return run(body, seconds, null, launch);
    }

    public CompletableFuture<String> run(NumenPlayer body,int seconds,String jsonArgs,Supplier<CompletableFuture<String>> launch) {
        if (!stopping && (parked || active != null) && jsonArgs != null && !jsonArgs.isBlank()) {
            return ReadOnlyLua.runSidecar(body, jsonArgs, active != null ? active : "parked");
        }
        if (blocked() || active!=null) return CompletableFuture.completedFuture(
                ToolOutcome.failure(blocked()?"parked or stopping. Read control status.":"Busy. program_id="+active));
        String id="p-"+UUID.randomUUID();
        active=id;
        UUID companionId = body.getUUID();
        var server=body.level().getServer();
        var reply=new CompletableFuture<String>();
        try {
            launch.get().whenComplete((raw,ex) -> server.execute(() -> {
                if (id.equals(active)) {
                    active=null;
                    last=id+" "+(stopping?"cancelled":ex!=null || ToolOutcome.failed(raw)?"failed":"returned");
                    stopping=false;
                }
                String outcome=ex==null?raw:ToolOutcome.failure(ex.toString());
                if (!reply.complete(outcome) && events!=null) {
                    String message=ToolOutcome.modelText(outcome);
                    String bodyText = last + " " + truncatePreservingOutput(message, 2500);
                    if (!body.isRemoved()) {
                        events.emit(body,EVENT,Map.of("program_id",id),bodyText,true);
                    } else {
                        com.dwinovo.numen.api.brain.CompanionLoops.get(companionId)
                                .ifPresent(loop -> loop.submitEvent(EVENT, bodyText));
                    }
                }
            }));
            CompletableFuture.delayedExecutor(Math.max(1,seconds-2),TimeUnit.SECONDS).execute(() ->
                    reply.complete(ToolOutcome.success("running program_id="+id+". Use control or get_events. Do not replay.")));
        } catch (RuntimeException e) {
            active=null;
            reply.complete(ToolOutcome.failure(e.toString()));
        }
        return reply;
    }

    /** Keeps header/stderr and stdout tail when truncating an async program receipt. */
    public static String truncatePreservingOutput(String message, int limit) {
        if (message == null || message.length() <= limit) {
            return message == null ? "" : message;
        }
        int head = Math.max(0, (int) (limit * 0.65));
        int tail = Math.max(0, limit - head - 32);
        return message.substring(0, head) + "\n...[truncated]...\n"
                + message.substring(message.length() - tail);
    }
}
