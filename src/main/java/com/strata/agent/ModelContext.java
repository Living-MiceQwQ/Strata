package com.strata.agent;

import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Projects transient state and a smaller view of old diagnostics into model requests. */
public final class ModelContext {
    private static final int RECENT_MESSAGES = 32;
    private static final int OLD_TOOL_LIMIT = 2400;
    private static final Set<String> DIAGNOSTICS = Set.of("gone", "server_message", "strata_probe",
            "strata_survival_supplies");
    private static final Pattern EVENT = Pattern.compile("<event kind=\"([^\"]+)\"[^>]*>.*?</event>", Pattern.DOTALL);
    private static final Pattern INTERRUPTED_TASK = Pattern.compile(
            "<event kind=\"task_finished\"[^>]*\\bid=\"(t\\d+)\"[^>]*\\bstatus=\"interrupted\"[^>]*>");
    private static final Pattern RUNNING_RECEIPT = Pattern.compile("(; )(t\\d+) keeps running");
    private static final Pattern BREATH_COUNTDOWN = Pattern.compile("; air left \\d+s(?=\\.</water>)");
    private static final Pattern BREATH_REPORT = Pattern.compile(
            ": \\d+s of air left, about \\d+s from air| with \\d+s of air left(?= and no opening)");
    private static final Pattern MEAL_HUNGER = Pattern.compile(
            " — hunger \\d+/20(?: \\(\\+\\d+\\))?(?:, (?=HP ))?");
    private static final Pattern FULL_HUNGER = Pattern.compile(" \\(hunger \\d+/20\\)");
    private static final Pattern WORN_TAG = Pattern.compile("<worn>.*?</worn>");
    private static final Pattern BODY_PAUSE = Pattern.compile("<body_task_pause id=\"(t\\d+)\" by=\"([^\"]*)\"/>");
    private static final Pattern CURRENT_TASK = Pattern.compile(
            "<current_task id=\"(t\\d+)\"([^>]*?) state=\"running\"([^>]*)>(.*?)</current_task>", Pattern.DOTALL);
    private static final String STANDING_TASK = ". This is a STANDING job — it has no finish line and will NEVER send a "
            + "task_finished event. It keeps running until something replaces it.";
    private static final String FINITE_TASK = ". This background call is ACTIVE and will send a task_finished event when it ends.";
    public static final String HURT_DIRECTIVE = "; decide now whether to fight back, fall back, or break line of sight";
    private static final ThreadLocal<Boolean> BODY_ENDED = new ThreadLocal<>();

    private ModelContext() {}

    public static <T> T onBodyEnded(Supplier<T> cancel) {
        BODY_ENDED.set(true);
        try {
            return cancel.get();
        } finally {
            BODY_ENDED.remove();
        }
    }

    public static boolean bodyEnded() {
        return Boolean.TRUE.equals(BODY_ENDED.get());
    }

    public static String bodyState(String xml) {
        return BODY_PAUSE.matcher(BREATH_COUNTDOWN.matcher(xml).replaceAll("")).replaceAll("");
    }

    public static String breathEvent(String event) {
        return event.contains(" reflex=\"breath\"") ? BREATH_REPORT.matcher(event).replaceAll("") : event;
    }

    public static String mealMessage(String message) {
        return FULL_HUNGER.matcher(MEAL_HUNGER.matcher(message)
                .replaceFirst(match -> message.length() == match.end() ? "" : " — ")).replaceAll("");
    }

    public static String runtime(String xml) {
        Matcher pause = BODY_PAUSE.matcher(xml);
        String pausedId = null;
        String pausedBy = null;
        if (pause.find()) {
            pausedId = pause.group(1);
            pausedBy = pause.group(2);
            xml = pause.replaceFirst("");
        }
        xml = bodyState(xml).replaceFirst("(\\nempty slots=\\d+ of \\d+\\nholding )\\(already counted above\\)=main ",
                "$1(main included, offhand separate)=main ");
        if (xml.contains("<equipment ")) {
            xml = WORN_TAG.matcher(xml).replaceAll("");
        }
        Matcher current = CURRENT_TASK.matcher(xml);
        if (!current.find()) {
            return xml;
        }
        String id = current.group(1);
        xml = xml.replaceFirst("<active_job id=\\\"" + id + "\\\"[^>]*?/>","");
        current = CURRENT_TASK.matcher(xml);
        if (!current.find()) return xml;
        String state = id.equals(pausedId) ? "paused\" by=\"" + pausedBy : "running";
        String description = current.group(4).replace(STANDING_TASK, "").replace(FINITE_TASK, "");
        return current.replaceFirst(Matcher.quoteReplacement("<current_task id=\"" + id + "\"" + current.group(2)
                + " state=\"" + state + "\"" + current.group(3) + ">" + description + "</current_task>"));
    }

    /** Project an outgoing copy and keep tool call IDs paired. */
    public static List<ConvoState.Msg> project(List<ConvoState.Msg> history) {
        var projected = new ArrayList<>(history);
        Set<String> seenDiagnostics = new HashSet<>();
        Set<String> help = new HashSet<>();
        Set<String> repeatedReads = new HashSet<>();
        var repeatedErrors = new HashMap<String,Integer>();
        var earliest = new HashMap<String,Integer>();
        int oldEnd = Math.max(0, history.size() - RECENT_MESSAGES);
        for (int i = history.size() - 1; i >= 0; i--) {
            ConvoState.Msg message = history.get(i);
            if (message instanceof ConvoState.Msg.User boundary && (!isEvents(boundary.content())
                    || boundary.content().contains("death") || boundary.content().contains("permission")
                    || boundary.content().contains("dimension") || boundary.content().contains("respawn"))) {
                // Never replace the first evidence of a failure or cross an owner request / body change.
                earliest.values().forEach(index -> projected.set(index, history.get(index)));
                earliest.clear();
                repeatedReads.clear();
                repeatedErrors.clear();
                help.clear();
                seenDiagnostics.clear();
            }
            if (message instanceof ConvoState.Msg.User user && isEvents(user.content())) {
                String content = eventBlock(user.content(), i < oldEnd, seenDiagnostics);
                if (content.isEmpty()) {
                    projected.set(i, null);
                } else if (!content.equals(user.content())) {
                    projected.set(i, new ConvoState.Msg.User(content));
                }
            } else if (message instanceof ConvoState.Msg.Tool error && error.content().length() > 256
                    && error.content().startsWith("{\"success\":false,\"message\":")
                    && !error.content().contains("accepted_writes") && !error.content().contains("recent_effects")
                    && !error.content().contains("permission") && !error.content().contains("pickup_pending")
                    && !error.content().contains("task_id") && !error.content().contains("stdout:")
                    && repeatedErrors.merge(error.content(),1,Integer::sum) > 1 && i < oldEnd) {
                earliest.put(error.content(), i);
                projected.set(i,new ConvoState.Msg.Tool(error.toolCallId(),
                        "{\"success\":false,\"message\":\"Same error repeated later. Occurrences from here: "
                                + repeatedErrors.get(error.content()) + "\"}"));
            } else if (message instanceof ConvoState.Msg.Tool same && same.content().length() > 256
                    && same.content().startsWith("{\"success\":true,\"message\":\"ok")
                    && same.content().contains("stdout:") && !same.content().contains("stderr:")
                    && !same.content().contains("accepted_writes") && !same.content().contains("recent_effects")
                    && !same.content().contains("---@") && !same.content().contains("task_id")
                    && !repeatedReads.add(same.content()) && i < oldEnd) {
                projected.set(i, new ConvoState.Msg.Tool(same.toolCallId(),
                        "{\"success\":true,\"message\":\"Identical output repeated later.\"}"));
            } else if (message instanceof ConvoState.Msg.Tool duplicate && duplicate.content().length() > 512
                    && duplicate.content().startsWith("{\"success\":true,\"message\":\"ok")
                    && !duplicate.content().contains("recent_effects") && !duplicate.content().contains("task_id")
                    && !duplicate.content().contains("stderr:") && !duplicate.content().contains("accepted_writes")
                    && duplicate.content().contains("---@") && duplicate.content().contains("stdout:")
                    && !help.add(duplicate.content())) {
                projected.set(i, new ConvoState.Msg.Tool(duplicate.toolCallId(),
                        "{\"success\":true,\"message\":\"Identical documentation repeated later in this history.\"}"));
            } else if (i < oldEnd && message instanceof ConvoState.Msg.Tool tool
                    && tool.content().length() > OLD_TOOL_LIMIT) {
                String result = shortenOldScriptOutput(tool.content());
                if (!result.equals(tool.content())) {
                    projected.set(i, new ConvoState.Msg.Tool(tool.toolCallId(), result));
                }
            }
        }
        earliest.values().forEach(index -> projected.set(index, history.get(index)));
        projected.removeIf(java.util.Objects::isNull);
        return List.copyOf(projected);
    }

    private static boolean isEvents(String content) {
        return content.startsWith("<events>\n") && content.endsWith("\n</events>");
    }

    private static String eventBlock(String content, boolean old, Set<String> seen) {
        var lastInBlock = new HashMap<String, Integer>();
        if (old) {
            EVENT.matcher(content).results().forEach(match -> lastInBlock.put(match.group(1), match.start()));
        }
        Set<String> interrupted = new HashSet<>();
        INTERRUPTED_TASK.matcher(content).results().forEach(match -> interrupted.add(match.group(1)));
        String projected = EVENT.matcher(content).replaceAll(match -> {
            String kind = match.group(1);
            String event = match.group();
            if (kind.equals("hungry") || kind.equals("targeted")) {
                return "";
            }
            if (DIAGNOSTICS.contains(kind)) {
                if (old && (lastInBlock.get(kind) != match.start() || seen.contains(kind))) {
                    return "";
                }
                seen.add(kind);
            }
            if (kind.equals("companion_hurt")) {
                event = event.replace(HURT_DIRECTIVE, "");
            } else if (kind.equals("reflex")) {
                event = breathEvent(event);
            } else if (kind.equals("task_finished") && event.contains(" task=\"numen.inv.eat\"")) {
                int contentStart = event.indexOf('>') + 1;
                String endTag = "</event>";
                event = event.substring(0, contentStart)
                        + mealMessage(event.substring(contentStart, event.length() - endTag.length())) + endTag;
            } else if (kind.equals("program_stopped")) {
                event = RUNNING_RECEIPT.matcher(event).replaceAll(ref -> Matcher.quoteReplacement(
                        interrupted.contains(ref.group(2)) ? "; " + ref.group(2) + " was interrupted" : ref.group()));
            }
            return Matcher.quoteReplacement(event);
        });
        if (projected.equals(content)) {
            return content;
        }
        String events = projected.substring("<events>\n".length(), projected.length() - "</events>".length()).strip();
        return events.isEmpty() ? "" : "<events>\n" + events + "\n</events>";
    }

    private static String shortenOldScriptOutput(String result) {
        try {
            var json = JsonParser.parseString(result);
            if (!json.isJsonObject()) {
                return result;
            }
            var receipt = json.getAsJsonObject();
            if (receipt.has("recent_effects") || receipt.has("accepted_writes") || result.contains("pickup_pending")
                    || result.contains("task_id") || result.contains("permission")) return result;
            if (!receipt.has("success") || !receipt.has("message") || !receipt.get("message").isJsonPrimitive()
                    || !receipt.getAsJsonPrimitive("message").isString()) {
                return result;
            }
            String message = receipt.get("message").getAsString();
            int stdout = message.indexOf("\nstdout:\n");
            if (!message.startsWith("The script ") || stdout < 0 || message.length() - stdout <= OLD_TOOL_LIMIT) {
                return result;
            }
            receipt.addProperty("message", message.substring(0, stdout + 1200)
                    + "\n[Middle of earlier stdout omitted]\n" + message.substring(message.length() - 800));
            return receipt.toString();
        } catch (JsonParseException ignored) {
            return result;
        }
    }
}
