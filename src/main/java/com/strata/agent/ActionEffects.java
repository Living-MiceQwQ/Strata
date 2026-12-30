package com.strata.agent;

import com.dwinovo.numen.task.build.BuildCompanionTask.Placed;
import com.dwinovo.numen.task.dig.DigCompanionTask.Dug;
import com.google.gson.*;
import java.util.*;
import com.dwinovo.numen.api.task.TaskRecord;
import com.dwinovo.numen.api.task.TaskResult;
import com.dwinovo.numen.task.dig.DigTaskRecord;

/** Cross from the server task completion to the agent serial executor without retaining a body. */
public final class ActionEffects {
    private ActionEffects() {}
    private static final Map<String,LinkedHashMap<String,JsonObject>> outcomes = new LinkedHashMap<>();
    private static final Map<String,Diagnosis> clickDiagnoses = new java.util.concurrent.ConcurrentHashMap<>();

    public record Diagnosis(String reason, String observed, String retryWhen) {}

    public static void recordClickDiagnosis(String taskPublicId, String reason, String observed, String retryWhen) {
        if (taskPublicId == null || taskPublicId.isBlank() || reason == null || reason.isBlank()) return;
        if (clickDiagnoses.size() > 256) clickDiagnoses.clear();
        clickDiagnoses.put(taskPublicId, new Diagnosis(reason, observed, retryWhen));
    }

    public static Diagnosis consumeClickDiagnosis(String taskPublicId) {
        return taskPublicId == null ? null : clickDiagnoses.remove(taskPublicId);
    }

    public static Diagnosis peekClickDiagnosis(String taskPublicId) {
        return taskPublicId == null ? null : clickDiagnoses.get(taskPublicId);
    }

    public static String completion(int completed, int requested) {
        return completed == requested ? "achieved" : completed == 0 ? "none" : "partial";
    }

    public static int limit(TaskRecord<?> task) {
        return task instanceof DigTaskRecord dig ? dig.count : 0;
    }

    public static String status(TaskRecord<?> task, TaskResult result) {
        if (!result.success()) return result.timedOut() ? "timeout" : result.interrupted() ? "interrupted" : "failed";
        var effect = describe(result.value(), limit(task));
        return effect == null ? "done" : status(effect);
    }

    public static String status(JsonObject effect) {
        return switch (effect.get("effect").getAsString()) {
            case "partial" -> "partial";
            case "none" -> "failed";
            default -> "done";
        };
    }

    // Only the encoding of this result needs its task's count. No global task history.
    private static final ThreadLocal<Integer> encodingLimit = new ThreadLocal<>();
    private static final ThreadLocal<String> encodingTaskId = new ThreadLocal<>();
    public static void deliver(TaskRecord<?> task, Runnable deliver) {
        Integer before = encodingLimit.get();
        String beforeId = encodingTaskId.get();
        encodingLimit.set(limit(task));
        encodingTaskId.set(task == null ? null : task.publicId());
        try { deliver.run(); }
        finally {
            if (before == null) encodingLimit.remove(); else encodingLimit.set(before);
            if (beforeId == null) encodingTaskId.remove(); else encodingTaskId.set(beforeId);
        }
    }

    public static JsonObject describe(Object value) {
        return describe(value, Objects.requireNonNullElse(encodingLimit.get(),0), encodingTaskId.get());
    }

    public static JsonObject describe(Object value, int limit) {
        return describe(value, limit, null);
    }

    public static JsonObject describe(Object value, int limit, String taskPublicId) {
        var effect = new JsonObject();
        if (value instanceof Placed p) {
            effect.addProperty("effect", completion(p.completed(), p.requested()));
            effect.addProperty("requested", p.requested());
            effect.addProperty("completed", p.completed());
            effect.addProperty("placed",p.placed());
            effect.addProperty("direct", p.setDirectly());
            if (!p.unplaced().isEmpty()) {
                var first = p.unplaced().getFirst();
                boolean self=first.kind().equals("blocked_by_entity") && first.says().contains("you are standing in it");
                effect.addProperty("reason", self ? "occupied_by_self" : first.kind());
                effect.addProperty("observed", first.says());
                if (self) effect.addProperty("retry_when","Move clear of the requested cell.");
                else first.hint().ifPresent(h -> effect.addProperty("retry_when", h));
            }
        } else if (value instanceof Dug d) {
            int candidates = d.dug() + d.left();
            int requested = limit > 0 ? Math.min(limit,candidates) : candidates;
            effect.addProperty("requested", requested);
            effect.addProperty("remaining_candidates", d.left());
            effect.addProperty("effect", completion(d.dug(), requested));
            effect.addProperty("dug", d.dug());
            effect.addProperty("left", d.left());
            var items = new JsonObject();
            for (var drop : d.drops()) {
                if (drop.fate() != com.dwinovo.numen.act.Drops.Fate.PICKED_UP || drop.by().filter("you"::equals).isEmpty()) continue;
                items.addProperty(drop.item(), drop.count() + (items.has(drop.item()) ? items.get(drop.item()).getAsInt() : 0));
            }
            effect.add("picked_items",items);
        } else if (value instanceof com.dwinovo.numen.tools.Clicks.Clicked clicked) {
            effect.addProperty("effect", clicked.changes().isEmpty() ? "no_change_observed" : "change_observed");
            if (clicked.changes().isEmpty()) {
                Diagnosis diag = taskPublicId == null ? null : consumeClickDiagnosis(taskPublicId);
                if (diag == null && clicked.aim().isPresent() && clicked.block().isPresent()
                        && !clicked.aim().get().equals(clicked.block().get().pos())) {
                    var hitBlock = clicked.block().get();
                    diag = new Diagnosis("obstructed",
                            "Crosshair hit " + hitBlock.name() + " at " + hitBlock.pos().toShortString()
                                    + " instead of aimed " + clicked.aim().get().toShortString(),
                            "Move to a clearer vantage point or clear the obstructing block.");
                }
                if (diag != null) {
                    effect.addProperty("reason", diag.reason());
                    if (diag.observed() != null && !diag.observed().isBlank()) {
                        effect.addProperty("observed", diag.observed());
                    }
                    if (diag.retryWhen() != null && !diag.retryWhen().isBlank()) {
                        effect.addProperty("retry_when", diag.retryWhen());
                    }
                } else {
                    effect.addProperty("reason", "outcome_unknown");
                    effect.addProperty("retry_when","Check aim, held item and target state first");
                }
            } else if (taskPublicId != null) {
                consumeClickDiagnosis(taskPublicId);
            }
        } else if (value instanceof com.dwinovo.numen.tools.CraftOps.Crafted craft) {
            effect.addProperty("effect", craft.crafted() > 0 ? "produced" : "none");
            effect.addProperty("crafted", craft.crafted());
            effect.addProperty("carrying", craft.carrying());
        } else return null;
        return effect;
    }

    public static synchronized void record(String call, String job, JsonObject outcome) {
        if (call == null || outcome == null || call.lastIndexOf('#') < 1) return;
        String id = call.substring(0,call.lastIndexOf('#'));
        var byJob = outcomes.computeIfAbsent(id, ignored -> new LinkedHashMap<>());
        byJob.put(job,outcome);
        if (byJob.size() > 8) byJob.pollFirstEntry();
        if (outcomes.size() > 128) outcomes.remove(outcomes.keySet().iterator().next());
    }

    public static synchronized String attach(String id, String receipt) {
        var jobs = outcomes.remove(id);
        if (jobs == null) return receipt;
        var result = JsonParser.parseString(receipt).getAsJsonObject();
        var effects = new JsonObject();
        jobs.forEach(effects::add);
        result.add("recent_effects",effects);
        result.addProperty("message",result.get("message").getAsString()+"\nRecent task effects: "+effects);
        return result.toString();
    }
}
