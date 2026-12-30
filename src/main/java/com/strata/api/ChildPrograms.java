package com.strata.api;

import com.dwinovo.numen.api.brain.CompanionLoops;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.program.CallObserver;
import com.dwinovo.numen.api.program.ServerPrograms;
import com.dwinovo.numen.api.sdk.Pending;
import com.dwinovo.numen.api.task.CompanionTickDispatcher;
import com.dwinovo.numen.api.task.TaskRecord;
import com.dwinovo.numen.script.*;
import com.google.gson.*;
import com.strata.StrataMod;
import com.strata.agent.ActionEffects;
import com.strata.agent.AgentAccess;
import net.minecraft.server.MinecraftServer;

import java.util.*;

/** Server thread owns tickets and task links. The observer only reads game state in sent(). */
public final class ChildPrograms {
    private ChildPrograms() {}
    private static final Map<String,Entry> tickets = new LinkedHashMap<>();
    private static final Map<UUID,Entry> active = new HashMap<>();
    private static final Map<String,Entry> tasks = new HashMap<>();
    private static final List<Wait> waits = new ArrayList<>();

    private record Wait(Entry entry, String call, int until, boolean body, Pending<SubagentApi.Result> reply) {}
    private static final class Entry implements CallObserver {
        final UUID child, parent;
        final String id = UUID.randomUUID().toString(), parentCall;
        String task = "", state = "none", effect = "", receipt, failure = "";
        boolean successful, invalid, truncated;
        Entry(NumenPlayer caller, NumenPlayer target, String call) {
            parent = caller.getUUID();
            child = target.getUUID();
            parentCall = call;
        }
        @Override public void sent(String call) {
            var current = CompanionTickDispatcher.currentTaskFor(child);
            if (current != null && call.equals(current.getToolCallId())) track(current);
        }
        void track(TaskRecord<?> record) {
            if (task.equals(record.publicId())) return;
            tasks.remove(task, this);
            task = record.publicId();
            state = "running";
            effect = "";
            tasks.put(task,this);
            StrataMod.LOG.info("[strata-child] parent={} child={} ticket={} call={} job={}", parent,child,id,parentCall,task);
            if (record.getResult() != null) finished(record,record.getResult());
        }
        boolean ready(boolean body) {
            return receipt != null && (!body || !state.equals("running"));
        }
        SubagentApi.Result result() {
            return new SubagentApi.Result(receipt != null, receipt == null ? "" : receipt, id,
                    receipt == null ? "pending" : successful ? "success" : "failed", failure, task, state, effect, truncated);
        }
        void report(String call) {
            var detail = new JsonObject();
            detail.addProperty("ticket",id);
            detail.addProperty("child",child.toString());
            detail.addProperty("program",result().program());
            if (!failure.isEmpty()) detail.addProperty("error",failure);
            if (truncated) detail.addProperty("truncated",true);
            if (!task.isEmpty()) {
                detail.addProperty("task",task);
                detail.addProperty("task_state",state);
                if (!effect.isEmpty()) detail.add("effect",JsonParser.parseString(effect));
            }
            ActionEffects.record(call, "child-" + id,detail);
        }
        void received(String raw) {
            receipt = raw;
            try {
                var data = JsonParser.parseString(raw).getAsJsonObject();
                successful = data.get("success").getAsBoolean();
                String message = data.get("message").getAsString();
                truncated = message.contains("cut at 6000") || message.contains("characters; it was");
                if (!successful) failure = message.lines().findFirst().orElse("failed");
                if (failure.length() > 240) failure = failure.substring(0,240);
            } catch (RuntimeException invalidReceipt) {
                failure = "Invalid child receipt";
            }
            active.remove(child,this);
            report(parentCall);
            StrataMod.LOG.info("[strata-child] ticket={} child={} program={} task={} state={}",id,child,result().program(),task,state);
        }
    }

    public static void clear() { tickets.clear(); active.clear(); tasks.clear(); waits.clear(); }

    static boolean busy(NumenPlayer child) {
        return active.containsKey(child.getUUID()) || ServerPrograms.running(child.getUUID())
                || CompanionLoops.get(child.getUUID()).map(loop -> loop.phase() != null).orElse(false);
    }

    static String launch(NumenPlayer parent, NumenPlayer child, String call, String lua, Pending<String> sync) {
        if (busy(child)) throw error("busy: model or program already active on " + child.getScoreboardName()
                + ". Check status before replacing it.");
        var entry = new Entry(parent,child,call);
        tickets.put(entry.id,entry);
        active.put(entry.child,entry);
        entry.report(call);
        try {
            ServerPrograms.launch(child,"subagent",lua,entry,raw -> {
                entry.received(raw);
                if (sync != null) sync.complete(raw);
            });
        } catch (RuntimeException ex) {
            active.remove(entry.child,entry);
            tickets.remove(entry.id);
            throw ex;
        }
        var it = tickets.values().iterator();
        while (tickets.size() > 256 && it.hasNext()) if (it.next().ready(true)) it.remove();
        return entry.id;
    }

    static String latest(UUID parent, UUID child) {
        String latest = "";
        for (Entry e : tickets.values()) if (parent.equals(e.parent) && child.equals(e.child)) latest = e.id;
        return latest;
    }

    public static void accepted(UUID body, TaskRecord<?> task) {
        var entry = active.get(body);
        if (entry != null) entry.track(task);
    }

    public static void finished(TaskRecord<?> record, com.dwinovo.numen.api.task.TaskResult result) {
        var entry = tasks.remove(record.publicId());
        if (entry == null) return;
        entry.state = ActionEffects.status(record,result);
        var observed = ActionEffects.describe(result.value(),ActionEffects.limit(record));
        if (observed != null) entry.effect = observed.toString();
    }

    /** Death drops the native task without setResult. Its task_finished event is the terminal receipt. */
    public static void terminal(UUID child, String task, String status) {
        Entry entry = tasks.get(task);
        if (entry == null || !entry.child.equals(child) || !task.equals(entry.task)) return;
        tasks.remove(task, entry);
        entry.state = status;
    }

    public static void invalidate(NumenPlayer body) {
        Entry entry = active.get(body.getUUID());
        if (entry != null) entry.invalid = true;
    }

    public static boolean invalid(NumenPlayer body) {
        var e = active.get(body.getUUID());
        if (e == null) return false;
        if (e.invalid) return true;
        var parent = body.level().getServer().getPlayerList().getPlayer(e.parent);
        return !(parent instanceof NumenPlayer p) || !AgentAccess.controls(p,body);
    }

    private static boolean owns(NumenPlayer parent, Entry e) {
        return e != null && parent.getUUID().equals(e.parent) && AgentAccess.controls(parent,e.child);
    }
    static Pending<SubagentApi.Result> result(NumenPlayer parent, String call, SubagentApi.Ticket ticket) {
        var entry = tickets.get(ticket.id());
        if (!owns(parent,entry)) throw error("Unknown or expired ticket.");
        int seconds = ticket.wait_seconds().orElse(0);
        if (seconds < 0 || seconds > 120) throw error("wait_seconds must be 0..120");
        boolean body = ticket.wait_body().orElse(true);
        if (seconds == 0 || entry.ready(body)) {
            entry.report(call);
            return Pending.of(entry.result());
        }
        var pending = Pending.<SubagentApi.Result>create();
        waits.add(new Wait(entry,call,parent.level().getServer().getTickCount()+seconds*20,body,pending));
        return pending;
    }

    public static void tick(MinecraftServer server) {
        if (waits.isEmpty()) return;
        var it = waits.iterator();
        while (it.hasNext()) {
            var w = it.next();
            var e = w.entry;
            var caller = server.getPlayerList().getPlayer(e.parent);
            if (!(caller instanceof NumenPlayer p) || !owns(p,e)) {
                it.remove();
                w.reply.fail(error("No longer authorized to read this ticket."));
            } else if (e.ready(w.body) || server.getTickCount() >= w.until) {
                it.remove();
                e.report(w.call);
                w.reply.complete(e.result());
            }
        }
    }

    private static ApiError error(String text) { return new ApiError(ErrorKind.FAILED,text,null); }
}
