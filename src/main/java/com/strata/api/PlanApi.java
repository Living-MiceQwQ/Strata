package com.strata.api;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.*;
import com.dwinovo.numen.api.task.CompanionTickDispatcher;
import com.dwinovo.numen.api.task.TaskRecord;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;

/** One pending Lua continuation per body. Only the immediately following program call may detach. */
public final class PlanApi {
    private String armed;
    private TaskRecord<?> active;
    private Pending<Boolean> waiting;
    private String next;
    private Object world;

    private PlanApi() {}

    public static PlanApi of(NumenPlayer body) {
        return body.state(PlanApi.class, PlanApi::new);
    }

    @Fn("For a supported long body job, call strata.plan.start() immediately before the job. For creative edits use strata.creative.await(id,30). The next job returns {task_id} on acceptance. End this script and plan one independent next job while it runs. Another start waits for the previous job to succeed. Use normal calls when results are needed.")
    public static Pending<Boolean> start(ServerCall call) {
        return of(call.her()).prepare(call);
    }

    static String following(String id) {
        int i = id.lastIndexOf('#');
        if (i < 0) throw new ApiError(ErrorKind.BAD_ARGUMENT, "Use inside a Lua program", null);
        return id.substring(0, i+1) + (Integer.parseInt(id.substring(i+1)) + 1);
    }

    private Pending<Boolean> prepare(ServerCall call) {
        var body = call.her();
        var current = CompanionTickDispatcher.currentTaskFor(body.getUUID());
        if (waiting != null || current != null && current != active)
            return Pending.failed(new ApiError(ErrorKind.FAILED, "Body already busy", null));
        String id = following(call.callId());
        if (current != null) {
            next = id;
            waiting = Pending.create();
            return waiting;
        }
        armed = id;
        world = body.level();
        return Pending.of(true);
    }

    public boolean consume(String id) {
        if (armed == null || !armed.equals(id)) return false;
        armed = null;
        return true;
    }

    public void accepted(NumenPlayer body) {
        active = CompanionTickDispatcher.currentTaskFor(body.getUUID());
        world = body.level();
    }

    public boolean expecting(String id) {
        return waiting != null && active != null && active.publicId().equals(id);
    }

    public void beforeTick(NumenPlayer body) {
        if (world != null && world != body.level()) {
            if (active != null && active == CompanionTickDispatcher.currentTaskFor(body.getUUID()))
                CompanionTickDispatcher.stopActive(body, TaskRecord.StopCause.BODY_LEFT);
            cancel();
        }
    }

    public void tick(NumenPlayer body) {
        if (world != null && (world != body.level() || !body.isAlive())) {
            cancel();
            return;
        }
        if (active == null || CompanionTickDispatcher.currentTaskFor(body.getUUID()) == active) return;
        var result = active.getResult();
        boolean ok = result != null && com.strata.agent.ActionEffects.status(active,result).equals("done")
                && active.getStopCause() == null
                && CompanionTickDispatcher.currentTaskFor(body.getUUID()) == null;
        var previous=active;
        active = null;
        if (waiting != null) {
            if (!ok) {
                var info=result==null?null:com.strata.agent.ActionEffects.describe(result.value(),com.strata.agent.ActionEffects.limit(previous));
                String reason=info!=null && info.has("reason") ? info.get("reason").getAsString()
                        : result==null ? "interrupted" : com.strata.agent.ActionEffects.status(previous,result);
                var pending=waiting;
                waiting=null;
                cancel();
                pending.fail(new ApiError(ErrorKind.INTERRUPTED,"Previous job "+previous.publicId()+" incomplete: "+reason,null));
                return;
            }
            armed = next;
            var done = waiting;
            waiting = null;
            done.complete(true);
        }
    }

    public void cancel() {
        var pending = waiting;
        waiting = null;
        active = null;
        armed = null;
        world = null;
        if (pending != null) pending.fail(new ApiError(ErrorKind.INTERRUPTED, "Previous job incomplete, interrupted or failed", null));
    }
}
