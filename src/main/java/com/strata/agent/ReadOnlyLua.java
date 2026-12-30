package com.strata.agent;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.agent.loop.Program;
import com.dwinovo.numen.api.agent.tool.ScriptTool;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.script.Modules;
import com.dwinovo.numen.api.sdk.ApiRegistry;
import com.dwinovo.numen.api.sdk.Dispatcher;
import com.dwinovo.numen.script.ApiReply;
import com.dwinovo.numen.script.ErrorKind;
import com.dwinovo.numen.script.Invocation;
import com.dwinovo.numen.script.ScriptCall;
import com.dwinovo.numen.script.ScriptCatalog;
import com.dwinovo.numen.script.ScriptRun;
import com.strata.api.WorkLuaEntries;
import net.minecraft.server.MinecraftServer;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Allows pure read-only Lua queries to run concurrently even while an overflowed background
 * program or parked state owns the body. Any mutating API call inside a sidecar program
 * is rejected before dispatch.
 */
public final class ReadOnlyLua {
    public static final String CALL_PREFIX = "ro-";
    private static final int TIMEOUT_SECONDS = 8;

    private static final Set<String> ALLOWED_PREFIXES = Set.of(
            "numen.status.",
            "numen.scan.",
            "numen.recipes_source.",
            "numen.api.",
            "numen.shape.",
            "numen.locate.",
            "strata.observe."
    );

    private static final Set<String> ALLOWED_FUNCTIONS = Set.of(
            "numen.inv.items",
            "numen.inv.count",
            "numen.inv.lookup",
            "numen.inv.craftable",
            "numen.inv.recipes",
            "numen.inv.read",
            "numen.module.list",
            "numen.module.show",
            "numen.task.status",
            "numen.permission.list",
            "numen.gui.view",
            "strata.creative.status",
            "strata.subagent.list",
            "strata.subagent.status",
            "strata.subagent.check",
            "strata.library.list",
            "strata.library.show",
            "strata.craft_state.sites",
            "strata.craft_state.capacity",
            "strata.craft_state.spare"
    );

    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "strata-readonly-lua");
        t.setDaemon(true);
        return t;
    });

    private ReadOnlyLua() {}

    public static boolean isReadOnlyCallId(String id) {
        return id != null && id.startsWith(CALL_PREFIX);
    }

    public static boolean isAllowed(String function) {
        if (function == null || function.isBlank()) {
            return false;
        }
        if (ALLOWED_FUNCTIONS.contains(function)) {
            return true;
        }
        for (String prefix : ALLOWED_PREFIXES) {
            if (function.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    public static CompletableFuture<String> runSidecar(NumenPlayer body, String jsonArgs, String activeProgramId) {
        if (jsonArgs == null || jsonArgs.isBlank()) {
            return CompletableFuture.completedFuture(ToolOutcome.failure(
                    "Busy. program_id=" + activeProgramId + ". Pass read-only Lua code or wait."));
        }
        String code;
        try {
            code = ScriptTool.code(jsonArgs);
        } catch (RuntimeException ex) {
            return CompletableFuture.completedFuture(ToolOutcome.failure(
                    "Busy. program_id=" + activeProgramId + ". Invalid lua arguments: " + ex.getMessage()));
        }
        if (code == null || code.isBlank()) {
            return CompletableFuture.completedFuture(ToolOutcome.failure(
                    "Busy. program_id=" + activeProgramId + ". Read-only Lua code is empty."));
        }

        UUID companion = body.getUUID();
        MinecraftServer server = body.level().getServer();
        String id = CALL_PREFIX + UUID.randomUUID();
        Modules modules = Modules.of(companion);
        ScriptCatalog catalog = ApiRegistry.catalog(modules);
        CompletableFuture<String> reply = new CompletableFuture<>();

        Program.Port port = new Program.Port() {
            @Override public ScriptCatalog catalog() { return catalog; }
            @Override public Invocation invocation(ScriptRun.Call call) { return Dispatcher.invocation(call); }
            @Override public ScriptCall.Finish finish(EventQueue.Entry entry) { return null; }
            @Override public void forward(EventQueue.Entry entry) {}
            @Override public long now() { return System.currentTimeMillis(); }

            @Override
            public void dispatch(String callId, Invocation inv, Consumer<String> callback) {
                if (!isAllowed(inv.function())) {
                    String pub = WorkLuaEntries.helpName(inv.function());
                    callback.accept(ApiReply.error(ErrorKind.FAILED,
                            "Busy (program_id=" + activeProgramId
                                    + "): only read-only queries are allowed concurrently; blocked " + pub,
                            "Wait for the active program to finish or cancel via control.", null).toString());
                    return;
                }
                server.execute(() -> {
                    NumenPlayer live = NumenPlayer.findByUuid(server, companion);
                    if (live == null) {
                        callback.accept(ApiReply.error(ErrorKind.INTERRUPTED,
                                "Companion unavailable during read-only query.", null, null).toString());
                        return;
                    }
                    Dispatcher.serve(inv.function(), inv.args(), live, companion, callId, callback);
                });
            }
        };

        Program program = new Program(id, code, port, EXECUTOR, outcome -> {
            String receipt = ProgramSummary.add(outcome.receipt(), outcome.calls());
            boolean ok = outcome.ending() != null && outcome.ending().status() == ScriptCall.Status.OK;
            String bodyText = ToolOutcome.modelText(receipt);
            String tagged = "[read-only concurrent; active=" + activeProgramId + "]\n" + bodyText;
            reply.complete(ok ? ToolOutcome.success(tagged) : ToolOutcome.failure(tagged));
        });
        EXECUTOR.execute(program::start);
        CompletableFuture.delayedExecutor(TIMEOUT_SECONDS, TimeUnit.SECONDS).execute(() -> {
            if (!reply.isDone()) {
                program.cancel(false);
                reply.complete(ToolOutcome.failure("Read-only concurrent query timed out after "
                        + TIMEOUT_SECONDS + "s (active=" + activeProgramId + ")."));
            }
        });
        return reply;
    }
}
