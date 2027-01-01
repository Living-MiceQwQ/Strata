package com.strata.api;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.CompanionTickDispatcher;
import com.dwinovo.numen.api.task.TaskRecord;
import com.dwinovo.numen.task.build.BuildCompanionTask.Placed;
import com.google.gson.JsonObject;
import java.util.UUID;

/** Body-local identity. Never replay a success or retain the level through an old record. */
public final class InFlight {
    private java.lang.ref.WeakReference<TaskRecord<?>> record = new java.lang.ref.WeakReference<>(null);
    private Object dimension;
    private UUID caller;
    private String name;
    private JsonObject options;

    private static final java.util.List<String> JOBS = java.util.List.of(
            "strata.move.travel", "numen.work.dig", "numen.build.place", "strata.vex.attack");

    public static boolean supports(String name) { return JOBS.contains(name); }

    public static String publicJobs() {
        return String.join(", ", JOBS.stream().map(WorkLuaEntries::helpName).toList());
    }

    public void remember(NumenPlayer body, TaskRecord<?> task, String name, JsonObject args, UUID caller) {
        this.record = new java.lang.ref.WeakReference<>(task);
        this.dimension = body.level().dimension();
        this.caller = caller;
        this.name = name;
        this.options = args.deepCopy();
    }

    private boolean same(NumenPlayer body, String fn, JsonObject args, UUID actor) {
        return body.isAlive() && body.level().dimension() == dimension && fn.equals(name)
                && java.util.Objects.equals(caller, actor) && args.equals(options);
    }

    public String match(NumenPlayer body, String fn, JsonObject args, UUID actor) {
        var current = CompanionTickDispatcher.currentTaskFor(body.getUUID());
        return current != null && current == record.get() && current.getResult() == null
                && current.getStopCause() == null && same(body,fn,args,actor) ? current.publicId() : null;
    }

    public boolean stillOccupied(NumenPlayer body, String fn, JsonObject args, UUID actor) {
        var task = record.get();
        if (task == null || !fn.equals("numen.build.place") || !same(body,fn,args,actor)
                || body.isCreative() || body.isSpectator() || task.getStopCause() != null
                || task.getResult() == null || !(task.getResult().value() instanceof Placed p)
                || p.requested() != 1 || p.completed() != 0 || p.unplaced().isEmpty()) return false;
        var reason = p.unplaced().getFirst();
        if (!reason.kind().equals("blocked_by_entity") || reason.first().isEmpty()) return false;
        var pos = reason.first().getFirst();
        return body.level().getBlockState(pos).isAir()
                && body.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(pos));
    }
}
