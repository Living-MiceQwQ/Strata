package com.strata.api;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.*;
import com.dwinovo.numen.api.sdk.Fn;
import com.dwinovo.numen.api.sdk.Pending;
import com.dwinovo.numen.api.sdk.Omitted;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.build.BuildStates;
import com.dwinovo.numen.build.Design;
import com.dwinovo.numen.permission.Verdict;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import com.strata.agent.Abilities;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;

/** One edit per body. Only ordinary block states can be restored, never inventory/NBT or indirect changes. */
public final class CreativeApi {
    private CreativeApi() {}
    public record Toggle(boolean enabled) {}
    // Strata can register before Numen. Do not auto-register Design as a Lua record
    // before the owning plugin has installed its Cells codec.
    public record Cells(Design value) {}
    public static final com.dwinovo.numen.api.sdk.Codec<Cells> CODEC = new com.dwinovo.numen.api.sdk.Codec<>() {
        public com.dwinovo.numen.script.ScriptType type() { return Design.CODEC.type(); }
        public Cells decode(Object data) { return new Cells(Design.CODEC.decode(data)); }
        public Object encode(Cells cells) { return Design.CODEC.encode(cells.value()); }
    };
    public record Blueprint(Cells design,
                            @Omitted("keep the base design unchanged. If provided, final cells win on overlap")
                            Optional<Cells> overlay,
                            @Omitted("no air-bounds check. If set {from,to}, unlisted cells inside bounds expect air")
                            Optional<ObserveApi.Region> bounds) {
        public Design merged() {
            var result = new LinkedHashMap<BlockPos, Design.Cell>();
            var layers = overlay.isEmpty() ? List.of(design.value()) : List.of(design.value(), overlay.get().value());
            for (Design layer : layers) {
                var seen = new HashSet<BlockPos>();
                for (var cell : layer.cells()) {
                    if (!seen.add(cell.pos())) throw error("Duplicate position within a layer: " + cell.pos());
                    result.put(cell.pos(), cell);
                    if (result.size() > MAX_CELLS) throw error("Maximum " + MAX_CELLS + " distinct cells.");
                }
            }
            if (bounds.isPresent()) {
                var box = bounds.get();
                long vol = (Math.abs((long) box.to().getX() - box.from().getX()) + 1L)
                        * (Math.abs((long) box.to().getY() - box.from().getY()) + 1L)
                        * (Math.abs((long) box.to().getZ() - box.from().getZ()) + 1L);
                if (vol > MAX_CELLS) throw error("bounds volume exceeds maximum " + MAX_CELLS + " cells: " + vol);
                for (BlockPos p : BlockPos.betweenClosed(box.from(), box.to())) {
                    BlockPos pos = p.immutable();
                    if (!result.containsKey(pos)) {
                        result.put(pos, new Design.Cell(pos, "minecraft:air"));
                        if (result.size() > MAX_CELLS) throw error("Maximum " + MAX_CELLS + " distinct cells.");
                    }
                }
            }
            return new Design(List.copyOf(result.values()));
        }
    }
    public record ShapeOp(String kind,
                          String block,
                          @Omitted("for box/cuboid/walls") Optional<BlockPos> from,
                          @Omitted("for box/cuboid/walls") Optional<BlockPos> to,
                          @Omitted("for cyl/hcyl/sphere/hsphere") Optional<BlockPos> center,
                          @Omitted("uniform radius for cyl/hcyl/sphere/hsphere") Optional<Double> radius,
                          @Omitted("X radius override") Optional<Double> rx,
                          @Omitted("Y radius override (sphere/hsphere)") Optional<Double> ry,
                          @Omitted("Z radius override") Optional<Double> rz,
                          @Omitted("1 (negative extends downward from center.y - 1)") Optional<Integer> height,
                          @Omitted("1 (for hcyl/hsphere/walls)") Optional<Integer> thickness) {}
    public record ShapeBatch(List<ShapeOp> ops,
                             @Omitted("false (set true to preview without writing)") Optional<Boolean> preview,
                             @Omitted("no air-bounds check. If set {from,to}, unlisted cells inside bounds expect air") Optional<ObserveApi.Region> bounds) {}
    public record Wait(String id, int seconds) {}
    public record Progress(String id, String phase, int cells, int inspected, int changed, int matched,
                           String detail, boolean terminal, boolean ok, int mismatched, boolean built) {
        public static Progress of(String id, String phase, int total, int cursor, int changed, int matched, String detail) {
            boolean verified = phase.equals("done") || phase.equals("undone") || phase.equals("previewed");
            boolean terminal = verified || phase.equals("failed") || phase.equals("cancelled") || phase.equals("idle");
            return new Progress(id, phase, total, cursor, changed, matched, detail, terminal,
                    phase.equals("previewed") || verified && matched == total, verified ? total - matched : -1,
                    phase.equals("done") && matched == total);
        }
    }
    private record Change(BlockPos pos, BlockState before, BlockState after, PlacedBlocks.Placer placer) {}
    public static final int MAX_CELLS = 16384;

    @Fn("Enable or disable contact pickup. Never chases drops. Off by default.")
    public static boolean pickup(ServerCall call, Toggle args) {
        Abilities.pickup(call.her(), args.enabled());
        return args.enabled();
    }

    @Fn("Preview only (never writes). Prefer strata.creative.shapes for geometric batches or numen.shape + build for custom Cells (up to 16384). Optional {overlay=finalCells, bounds={from=...,to=...}} checks unlisted cells inside bounds for stray non-air blocks. Use await(p.id,30).")
    public static Progress preview(ServerCall call, Blueprint args) {
        return start(call.her(), args.merged(), true);
    }

    @Fn("Queue 1..16384 loaded cells (prefer numen.shape to build Cells, or strata.creative.shapes for geometric batches). Air clears. Optional {overlay=finalCells, bounds={from=...,to=...}} merges into one undo. No NBT/block entities. Use await(p.id,30).")
    public static Progress build(ServerCall call, Blueprint args) {
        return start(call.her(), args.merged(), false);
    }

    @Fn("Expand geometric ops (box/cuboid, walls, cyl, hcyl, sphere, hsphere) server-side into one deduplicated edit up to 16384 cells (later ops overwrite earlier). Zero Lua loops; supports {preview=true, bounds={from=...,to=...}}. Use await(p.id,30).")
    public static Progress shapes(ServerCall call, ShapeBatch args) {
        var design = CreativeShapes.expand(args.ops(), args.bounds(), MAX_CELLS);
        return start(call.her(), design, args.preview().orElse(false));
    }

    @Fn("Match the edit ID. built=true only after phase done and matched==cells. Preview never writes. Active: preview/checking/writing/verifying/undo. Final: previewed/done/undone/failed/cancelled. mismatched=-1 until verified.")
    public static Progress status(ServerCall call) { return state(call.her()).progress(); }

    @Fn("Wait 1..120 seconds for this edit. Timeout returns current progress without cancelling. A preview is not a write. Verify build ID, done and matched==cells.")
    public static Pending<Progress> await(ServerCall call, Wait args) {
        var edit = state(call.her());
        if (!args.id().equals(edit.id) || edit.id.isEmpty()) throw error("Unknown or superseded edit id");
        if (args.seconds() < 1 || args.seconds() > 120) throw error("Expected 1..120 seconds");
        if (!edit.busy()) return Pending.of(edit.progress());
        if (edit.waiter != null) throw error("Already waiting on this edit");
        edit.timeout = args.seconds() * 20;
        edit.waiter = Pending.create();
        return edit.waiter;
    }

    @Fn("Cancel remaining changes. Already applied changes remain eligible for undo.")
    public static Progress cancel(ServerCall call) {
        interrupt(call.her());
        return status(call);
    }

    @Fn("Undo the last batch in reverse order. Skip changed cells and recheck permission. Cannot restore indirect effects.")
    public static Progress undo(ServerCall call) {
        var b = call.her();
        var state = state(b);
        if (state.busy() || state.history.isEmpty() || state.savedWorld != b.level())
            throw error("No undo available here or another operation is active.");
        state.begin((ServerLevel) b.level(), "undo", List.copyOf(state.history.reversed()));
        return state.progress();
    }

    private static ApiError error(String reason) { return new ApiError(ErrorKind.FAILED, reason, null); }
    private static Edit state(NumenPlayer b) { return b.state(Edit.class, Edit::new); }

    private static Progress start(NumenPlayer b, Design design, boolean preview) {
        var edit = state(b);
        if (edit.busy()) throw error("An edit is already running.");
        if (design.cells().isEmpty() || design.cells().size() > MAX_CELLS) throw error("Expected 1.." + MAX_CELLS + " cells.");
        var plan = new ArrayList<Change>();
        var seen = new HashSet<BlockPos>();
        var cache = new HashMap<String, BlockState>();
        for (var cell : design.cells()) {
            if (cell.block() == null || !seen.add(cell.pos())) throw error("Missing name or repeated position: " + cell.pos());
            try {
                var wanted = cache.computeIfAbsent(cell.block(), key -> BuildStates.parse(key, false).blockState());
                if (wanted.hasBlockEntity()) throw error("Block entity unsupported at " + cell.pos());
                plan.add(new Change(cell.pos(), null, wanted, null));
            } catch (IllegalArgumentException e) { throw error(e.getMessage()); }
        }
        edit.begin((ServerLevel) b.level(), preview ? "preview" : "checking", plan);
        return edit.progress();
    }

    public static String phase(NumenPlayer body) { return state(body).phase; }

    public static void interrupt(NumenPlayer b) {
        var edit = state(b);
        if (edit.busy()) edit.end("cancelled", "Stopped before completion");
    }

    public static void tick(NumenPlayer b) {
        var edit = state(b);
        if (!edit.busy()) return;
        if (!b.isAlive() || b.level() != edit.world || !Abilities.live(b).available("strata.creative.build")) {
            interrupt(b);
            return;
        }
        try {
            edit.step(b);
            if (edit.waiter != null && --edit.timeout <= 0) edit.notifyWaiter();
        }
        catch (RuntimeException e) {
            edit.end("failed", "World edit interrupted");
            com.strata.StrataMod.LOG.warn("Creative edit failed for {}", b.getUUID(), e);
        }
    }

    private static final class Edit {
        ServerLevel world, savedWorld;
        String phase = "idle", detail = "", id = "";
        Pending<Progress> waiter;
        int timeout;
        void notifyWaiter() {
            var pending = waiter;
            waiter = null;
            if (pending != null) pending.complete(progress());
        }
        int cursor, changed, matched, total, strayCount;
        List<String> straySamples = new ArrayList<>();
        List<Change> plan = List.of();
        final List<Change> history = new ArrayList<>();
        Progress progress() { return Progress.of(id, phase, total, cursor, changed, matched, detail); }
        boolean busy() { return !plan.isEmpty(); }
        void begin(ServerLevel level, String operation, List<Change> changes) {
            world = level;
            id = UUID.randomUUID().toString();
            phase = operation;
            plan = changes;
            cursor = changed = matched = strayCount = 0;
            straySamples.clear();
            total = changes.size();
            detail = "";
        }
        void end(String result, String message) {
            phase = result;
            detail = message;
            plan = List.of();
            world = null;
            notifyWaiter();
        }

        void step(NumenPlayer b) {
            long deadline = System.nanoTime() + 2_000_000L;
            var gate = Permission.gateFor(b);
            boolean undo = phase.equals("undo");
            for (int i = 0; i < 256 && cursor < total; i++) {
                if (i > 0 && System.nanoTime() >= deadline) break;
                var c = plan.get(cursor);
                BlockPos p = c.pos();
                if (!world.isInWorldBounds(p) || !world.getWorldBorder().isWithinBounds(p) || !world.hasChunkAt(p)) {
                    end("failed", "Unloaded or out of bounds: " + p);
                    return;
                }
                var here = world.getBlockState(p);
                var wanted = undo ? c.before() : c.after();
                if (phase.equals("verifying")) {
                    if (here == wanted) matched++;
                } else if (undo && here != c.after()) {
                    detail = "Skipped externally changed cells";
                } else if (here == wanted) {
                    matched++;
                } else if (here.hasBlockEntity() || !allowed(gate, p, here, wanted)) {
                    end("failed", "Requires explicit command(setblock) and block permissions, ordinary blocks only: " + p);
                    return;
                } else if (phase.equals("checking") || phase.equals("preview")) {
                    plan.set(cursor, new Change(p, here, wanted, null));
                    if (phase.equals("preview") && wanted.isAir() && !here.isAir()) {
                        strayCount++;
                        if (straySamples.size() < 16) {
                            straySamples.add("[" + p.getX() + "," + p.getY() + "," + p.getZ() + "]");
                        }
                    }
                } else {
                    if (!undo && here != c.before()) {
                        end("failed", "Cell changed after check: " + p);
                        return;
                    }
                    var placed = PlacedBlocks.of(world);
                    var prior = placed.placerAt(p, here);
                    if (!world.setBlockAndUpdate(p, wanted)) {
                        end("failed", "Could not change " + p);
                        return;
                    }
                    if (!undo) history.add(new Change(p, here, wanted, prior));
                    placed.forget(p);
                    if (undo && c.placer() != null && c.placer().known()) placed.record(p, c.placer());
                    else if (!undo && !wanted.isAir()) PlacedBlocks.placedBy(world, p, b);
                    changed++;
                    if (undo && world.getBlockState(p) == wanted) matched++;
                }
                cursor++;
            }
            if (cursor < total) return;
            switch (phase) {
                case "checking" -> {
                    if (matched == total) { end("done", "Already matched"); return; }
                    history.clear();
                    savedWorld = world;
                    phase = "writing";
                    cursor = matched = 0;
                }
                case "writing" -> { phase = "verifying"; cursor = matched = 0; }
                case "preview" -> {
                    String msg = (total - matched) + " cells would change";
                    if (strayCount > 0) {
                        msg += " (" + strayCount + " stray non-air: " + String.join(", ", straySamples)
                                + (strayCount > straySamples.size() ? ", ..." : "") + ")";
                    }
                    end("previewed", msg);
                }
                case "undo" -> { history.clear(); end("undone", detail); }
                default -> end("done", matched == total ? "" : "Some cells did not retain the requested state");
            }
        }

        boolean allowed(Gate gate, BlockPos p, BlockState old, BlockState next) {
            var tree = world.getServer().getCommands().getDispatcher().getRoot();
            var cmd = Action.command("setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " " + BuildStates.written(next), tree);
            return gate.judgeLive(cmd, world).kind() == Verdict.Kind.ALLOW
                    && (old.isAir() || gate.judgeLive(Action.breakBlock(p, old), world).kind() == Verdict.Kind.ALLOW)
                    && (next.isAir() || gate.judgeLive(Action.place(p, old, next.getBlock().asItem()), world).kind() == Verdict.Kind.ALLOW);
        }
    }
}
