package com.strata.api;

import com.dwinovo.numen.api.brain.CompanionLoops;
import com.dwinovo.numen.api.brain.Slot;
import com.dwinovo.numen.api.entity.CompanionRegistry;
import com.dwinovo.numen.api.entity.Companions;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.entity.SummonSetup;
import com.dwinovo.numen.api.program.ServerPrograms;
import com.dwinovo.numen.api.sdk.Fn;
import com.dwinovo.numen.api.sdk.Pending;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import com.strata.agent.AgentAccess;

import com.strata.agent.Abilities;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import java.util.Optional;
import com.dwinovo.numen.api.sdk.Omitted;
import com.strata.tactics.PlayerCombat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;

/** Delegation runs on the server thread. Never attach to an existing companion by name. */
public final class SubagentApi {
    private SubagentApi() {}

    public record Name(String name) {}
    public record Agent(String name, String profile) {}
    public record Program(String name, String lua) {}
    public record Message(String name, String task) {}
    public record Report(String text) {}

    public record Spawn(String name, @Omitted("autonomous for survival non-OP; direct for creative/OP") Optional<String> mode) {}
    private static final java.util.Set<UUID> incomplete = new HashSet<>();

    private static String profile(NumenPlayer body) {
        return CompanionLoops.get(body.getUUID()).map(loop -> loop.bound(Slot.PROVIDER)).orElse(null);
    }

    private static NumenPlayer controller(NumenPlayer body) {
        var server = body.level().getServer();
        while (profile(body) == null) {
            var id = AgentAccess.parentOf(body);
            if (id == null || !(server.getPlayerList().getPlayer(id) instanceof NumenPlayer parent)
                    || !AgentAccess.controls(parent, body)) throw failure("No online controller with a model profile.");
            body = parent;
        }
        return body;
    }

    @Fn("Create beside you. mode='autonomous' binds your model for tell(name,task). mode='direct' (run/start/parallel/result) requires Creative mode or OP/admin permission.")
    public static Pending<String> spawn(ServerCall call, Spawn args) {
        var parent = call.her();
        boolean canDirect = Abilities.live(parent).canDirectDelegate();
        String chosen = args.mode().orElse(canDirect ? "direct" : "autonomous");
        return switch (chosen) {
            case "direct" -> {
                if (!canDirect) {
                    throw new ApiError(ErrorKind.DENIED,
                            "mode='direct' requires Creative mode or OP/admin permission. Use mode='autonomous' with strata.subagent.tell(name, task).",
                            null);
                }
                yield create(parent, args.name(), Map.of());
            }
            case "autonomous" -> {
                String id = profile(controller(parent));
                if (id == null || com.dwinovo.numen.api.brain.CompanionBinding.find(parent.level().getServer(),
                        parent.getOwnerUuid(), Slot.PROVIDER, id) == null) throw failure("Controller model unavailable.");
                yield create(parent, args.name(), Map.of(Slot.PROVIDER, id));
            }
            default -> throw failure("Choose direct or autonomous.");
        };
    }

    @Fn("Create a survival subagent beside you with the named owner model profile. Use tell to assign work.")
    public static Pending<String> hire(ServerCall call, Agent args) {
        requireAdmin(call.her());
        return create(call.her(), args.name(), Map.of(Slot.PROVIDER, args.profile()));
    }

    private static BlockPos landing(NumenPlayer parent, NumenPlayer arriving) {
        for (BlockPos pos : BlockPos.withinManhattan(parent.blockPosition(), 6, 8, 6)) {
            if (safe(parent,pos,arriving)) return pos.immutable();
        }
        return null;
    }

    private static boolean safe(NumenPlayer actor, BlockPos pos, NumenPlayer arriving) {
        var level = actor.level();
        if (!level.isInWorldBounds(pos.above()) || !level.isInWorldBounds(pos.below())
                || !level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos)) return false;
        var floor = pos.below();
        var support = level.getBlockState(floor);
        return support.isFaceSturdy(level,floor,Direction.UP) && !support.is(Blocks.MAGMA_BLOCK)
                && !support.is(Blocks.CACTUS) && !support.is(Blocks.CAMPFIRE) && !support.is(Blocks.SOUL_CAMPFIRE)
                && level.isEmptyBlock(pos) && level.isEmptyBlock(pos.above())
                && level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                    new net.minecraft.world.phys.AABB(pos).expandTowards(0,1,0), e -> e != arriving).isEmpty();
    }

    private static Pending<String> create(NumenPlayer parent, String name, Map<Slot, String> slots) {
        var owner = parent.resolveOwnerPlayer();
        if (owner == null) throw failure("Owner must be online.");
        var initial = landing(parent, null);
        if (initial == null) throw failure("no_safe_landing: caller=" + parent.getScoreboardName()
                + " pos=" + parent.blockPosition().toShortString()
                + " range=6,8,6. Move the calling agent to supported ground before retrying.");
        var registry = CompanionRegistry.get(parent.level().getServer());
        if (registry.ownedBy(owner.getUUID()).stream().anyMatch(row -> row.getValue().name().equalsIgnoreCase(name)))
            throw failure("Name already belongs to an existing companion. Choose a fresh name.");
        Pending<String> pending = Pending.create();
        var setup = new SummonSetup(slots, false, null);
        Birth.place(setup, parent, initial, () -> Companions.summonFor(owner, name, setup, result -> {
            var child = result.body();
            if (child == null) {
                pending.fail(failure(result.problem() == null ? "Summon failed." : result.problem().getString()));
            } else {
                if (!AgentAccess.born(parent, child)) {
                    Companions.dormant(child.level().getServer(), child);
                    pending.fail(failure("Child " + child.getUUID() + " stored offline. Delegation unavailable. Recall and attach instead of recreating."));
                    return;
                }
                var pos = parent.isAlive() && !parent.isRemoved() ? landing(parent, child) : null;
                if (pos == null || parent.level() != child.level()) {
                    Companions.dormant(child.level().getServer(), child);
                    incomplete.add(child.getUUID());
                    pending.fail(failure("Landing changed. Child " + child.getUUID() + " stored offline. Use recall(name)."));
                    return;
                }
                child.teleportTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
                Abilities.refresh(child);
                if (!java.util.Objects.equals(slots.get(Slot.PROVIDER), profile(child))) {
                    pending.fail(failure("Created " + child.getUUID() + " but model binding differs. Check status, do not recreate."));
                    return;
                }
                pending.complete(child.getUUID().toString());
            }
        }));
        return pending;
    }

    @Fn("Execute one Lua program on your own helper (Creative/OP only). Returns JSON text, including child errors. For structured results use start then result.")
    public static Pending<String> run(ServerCall call, Program args) {
        requireDirect(call.her());
        var pending = Pending.<String>create();
        ChildPrograms.launch(call.her(),child(call.her(),args.name()),call.callId(),args.lua(),pending);
        return pending;
    }

    public record Ticket(String id, @Omitted("0") Optional<Integer> wait_seconds, @Omitted("true") Optional<Boolean> wait_body) {}
    public record Group(List<String> names, List<String> programs) {}
    public record Result(boolean done, String receipt, String ticket, String program, String error,
                         String task_id, String task_state, String effect, boolean truncated) {}

    public static void clear() { ChildPrograms.clear(); incomplete.clear(); }

    @Fn("Start child Lua without waiting (Creative/OP only). Returns a ticket for result(id). Stop with stop(name).")
    public static String start(ServerCall call, Program args) {
        requireDirect(call.her());
        return ChildPrograms.launch(call.her(),child(call.her(),args.name()),call.callId(),args.lua(),null);
    }

    @Fn("Dispatch parallel Lua programs in one server tick (Creative/OP only). Pass matching lists of child names and Lua strings. Check each returned ticket.")
    public static List<String> parallel(ServerCall call, Group group) {
        requireDirect(call.her());
        var names = group.names();
        if (names.isEmpty() || names.size() != group.programs().size()) throw failure("Expected matching nonempty lists.");
        var children = names.stream().map(name -> child(call.her(), name)).toList();
        if (new HashSet<>(children).size() != names.size()) throw failure("Duplicate child.");
        for (var child : children)
            if (ChildPrograms.busy(child)) throw failure("Child busy: " + child.getScoreboardName());
        var ids = new java.util.ArrayList<String>();
        for (int i = 0; i < names.size(); i++) {
            try {
                ids.add(ChildPrograms.launch(call.her(),children.get(i),call.callId(),group.programs().get(i),null));
            } catch (RuntimeException ex) {
                throw failure("Dispatch stopped at " + names.get(i) + ". Already launched in input order: "
                        + ids + ". Check result(id) before retrying. " + ex.getMessage());
            }
        }
        return ids;
    }

    @Fn("Check a ticket (Creative/OP only). Optional {wait_seconds=30,wait_body=true} waits up to 120s without cancelling. done means receipt available.")
    public static Pending<Result> result(ServerCall call, Ticket ticket) {
        requireDirect(call.her());
        return ChildPrograms.result(call.her(),call.callId(),ticket);
    }

    @Fn("Bind an existing owner model profile to your child. Pass the full ID, e.g. my:example.")
    public static boolean bind(ServerCall call, Agent args) {
        requireAdmin(call.her());
        var child = child(call.her(), args.name());
        if (args.profile().isBlank()) throw failure("A model profile is required.");
        String error = com.dwinovo.numen.api.brain.CompanionBinding.apply(child.level().getServer(),
                child.getOwnerUuid(), child.getUUID(), Slot.PROVIDER, args.profile());
        if (error != null) throw failure(error);
        return true;
    }

    @Fn("Queue a task for your model-bound subagent. Ask it to call strata.subagent.report(text) when done.")
    public static boolean tell(ServerCall call, Message args) {
        var child = child(call.her(), args.name());
        var loop = CompanionLoops.get(child.getUUID()).orElseThrow(() -> failure("Child loop unavailable."));
        if (ServerPrograms.running(child.getUUID())) throw failure("Child busy. Check status before assigning work.");
        if (loop.bound(Slot.PROVIDER) == null) throw failure("No model bound. Use strata.subagent.run.");
        loop.submitEvent("strata_delegate", "Task from parent " + call.her().getScoreboardName() + ": " + args.task());
        return true;
    }

    @Fn("Send a progress report to your parent agent.")
    public static boolean report(ServerCall call, Report args) {
        var child = call.her();
        var id = AgentAccess.parentOf(child);
        if (id == null || !(child.level().getServer().getPlayerList().getPlayer(id) instanceof NumenPlayer parent)
                || !AgentAccess.controls(parent, child)) throw failure("No authorized parent online.");
        var loop = CompanionLoops.get(controller(parent).getUUID()).orElseThrow(() -> failure("Parent loop unavailable."));
        loop.submitEvent("strata_delegate", "Report from " + child.getScoreboardName() + ": " + args.text());
        return true;
    }

    public record Child(String name, String uuid, boolean online) {}
    public record Rules(String name, boolean break_blocks, boolean place_blocks, boolean pickup,
                        boolean combat, boolean commands) {}

    @Fn("List your own linked subagents, including dormant companions.")
    public static List<Child> list(ServerCall call) {
        var parent = call.her();
        var server = parent.level().getServer();
        return CompanionRegistry.get(server).ownedBy(parent.getOwnerUuid()).stream()
                .filter(row -> AgentAccess.controls(parent, row.getKey()))
                .map(row -> new Child(row.getValue().name(), row.getKey().toString(),
                        NumenPlayer.findByUuid(server, row.getKey()) != null)).toList();
    }

    public record Status(@com.dwinovo.numen.api.sdk.Flatten ObserveApi.Snapshot snapshot,
                         boolean combat, boolean server_pvp, String pvp_tier, boolean pickup,
                         boolean commands, boolean break_blocks, boolean place_blocks, boolean delegate,
                         boolean can_direct, String permissions, String mode_of_control, boolean model_busy,
                         boolean program_busy, String task_id, String latest_ticket, String observed_epoch) {}

    @Fn("Preflight your online child before dispatch. Flags describe body grants only. Player targets follow server PvP, the child's pvp_tier, and creative/spectator immunity.")
    public static Status status(ServerCall call, Name args) {
        var body = child(call.her(), args.name());
        var a = Abilities.live(body);
        var tier = PlayerCombat.tier(body.getUUID());
        var task = com.dwinovo.numen.api.task.CompanionTickDispatcher.currentTaskFor(body.getUUID());
        return new Status(ObserveApi.inspect(body, body), a.callable("strata.vex.attack"),
                PlayerCombat.pvp(body.level()), tier.wire(), Abilities.pickup(body),
                a.callable("numen.mc.run"), !a.blocked().contains("break"), !a.blocked().contains("place"),
                true, a.canDirectDelegate(), "target and world permissions checked at execution",
                profile(body) == null ? "direct" : "autonomous",
                CompanionLoops.get(body.getUUID()).map(loop -> loop.phase() != null).orElse(false),
                ServerPrograms.running(body.getUUID()), task == null ? "" : task.publicId(),
                ChildPrograms.latest(call.her().getUUID(), body.getUUID()), Observation.of(body).epoch());
    }

    public record Check(String action,
                        @com.dwinovo.numen.api.sdk.Omitted("prospective fresh survival child") java.util.Optional<String> name,
                        @com.dwinovo.numen.api.sdk.Omitted("no player target") java.util.Optional<String> target) {}
    public record Preflight(String executor, boolean callable, boolean server_pvp, String permission, String detail) {}

    @Fn("Read-only preflight of a registered function for a fresh survival child or {name='Worker'}. Optional target accepts player name, kind@hex, or UUID for strata.vex.attack / numen.use.hit.")
    public static Preflight check(ServerCall call, Check args) {
        boolean pvp = PlayerCombat.pvp(call.her().level());
        String executor = args.name().orElse("prospective survival child");
        var body = args.name().map(n -> child(call.her(), n)).orElse(null);
        var action = args.action();

        var abilities = body != null ? Abilities.live(body) : new Abilities(false, false, false, false,
                false, false, true, com.strata.tactics.TacticalSettings.enabled()
                ? java.util.Set.of("awake", "not_mounted") : java.util.Set.of("awake", "not_mounted", "vex_disabled"));
        if (!abilities.callable(action)) return new Preflight(executor, false, pvp, "unavailable", abilities.explain(action));
        if (com.dwinovo.numen.api.sdk.ApiRegistry.function(action) == null) {
            if (body == null || args.target().isPresent() || !action.matches("(?:strata|numen)\\.\\w+\\.\\w+"))
                return new Preflight(executor,false,pvp,"unknown","Unknown registered action. Use a live child for Lua help.");
            String help = brief(body, action);
            return new Preflight(executor,false,pvp,"unknown",help.isEmpty() ? "Unknown action." : "Lua help only: " + help);
        }
        if (args.target().isEmpty()) return new Preflight(executor, true, pvp, "unknown",
                abilities.explain(action) + (body == null ? "" : " " + brief(body,action)));
        if (!action.equals("strata.vex.attack") && !action.equals("numen.use.hit"))
            throw failure("Player target applies only to strata.vex.attack or numen.use.hit");
        if (!pvp) return new Preflight(executor, false, false, "denied", "Server PvP disabled for player targets including companions.");
        var player = TargetLookup.resolvePlayer(call.her().level(), args.target().get());
        if (body == null || player == null)
            return new Preflight(executor, true, true, "unknown", "Both entities must be online to check permission.");
        var verdict = action.equals("numen.use.hit")
                ? hitBlock(body, player)
                : com.strata.api.StrataVexApi.attackBlock(body, player);
        return verdict == null ? new Preflight(executor, true, true, "allow", "Rechecked at execution.")
                : new Preflight(executor, false, true, verdict.kind().wire(), verdict.getMessage());
    }

    private static ApiError hitBlock(NumenPlayer body, net.minecraft.world.entity.Entity target) {
        var verdict = com.dwinovo.numen.api.permission.Permission.judge(body,
                com.dwinovo.numen.api.permission.Action.attack(target));
        if (!verdict.allowed()) {
            return new ApiError(verdict.kind() == com.dwinovo.numen.permission.Verdict.Kind.ASK
                    ? ErrorKind.NEEDS_CONSENT : ErrorKind.DENIED, verdict.reason(), null);
        }
        return null;
    }

    private static String brief(NumenPlayer body, String action) {
        var modules = com.dwinovo.numen.api.script.Modules.of(body.getUUID());
        var help = com.dwinovo.numen.api.sdk.ApiDocs.help(action, modules);
        if (help == null) return "";
        var lines = help.lines().map(String::strip).toList();
        var ordered = new java.util.LinkedHashSet<String>();
        lines.stream().filter(l -> l.contains(action + "(") && !l.contains("function ")).findFirst().ifPresent(ordered::add);
        lines.stream().filter(l -> l.contains("function " + action + "(")).findFirst().ifPresent(ordered::add);
        lines.stream().filter(l -> l.contains("@param") || l.contains("@return")).limit(7).forEach(ordered::add);
        String text = String.join(" ", ordered);
        return text.substring(0,Math.min(500,text.length()));
    }

    private static void halt(NumenPlayer parent, NumenPlayer child) {
        haltTree(parent, child, new HashSet<>());
    }

    private static void haltTree(NumenPlayer actor, NumenPlayer target, java.util.Set<UUID> visited) {
        if (target == null || !visited.add(target.getUUID())) return;
        // Cascade-stop online children controlled by target first.
        var server = target.level().getServer();
        for (var p : server.getPlayerList().getPlayers()) {
            if (p instanceof NumenPlayer grandchild && AgentAccess.controls(target, grandchild)) {
                haltTree(target, grandchild, visited);
            }
        }
        com.strata.agent.StopAttribution.record(target.getUUID(),
                com.strata.agent.StopAttribution.Origin.PARENT_AGENT,
                actor == null ? "" : actor.getScoreboardName());
        ChildPrograms.invalidate(target);
        CompanionLoops.get(target.getUUID()).ifPresent(loop -> loop.abort());
        ServerPrograms.stop(target);
        Abilities.stop(target);
    }

    @Fn("Stop the current child program, model turn, body job, and any online grandchildren it controls. Normal reflexes may resume.")
    public static boolean stop(ServerCall call, Name args) {
        halt(call.her(), child(call.her(), args.name()));
        return true;
    }

    public record PvP(String name, String tier) {}

    @Fn("Set a direct child's PvP tier up to your own. no_players, other_players, or any_player. The last grants unrestricted block breaking. Downgrades also cap descendants.")
    public static String pvp(ServerCall call, PvP args) {
        var body = child(call.her(), args.name());
        var tier = PlayerCombat.Tier.parse(args.tier());
        if (tier == null || !tier.wire().equals(args.tier()))
            throw failure("Expected no_players, other_players or any_player.");
        if (!PlayerCombat.setTier(body.getUUID(), tier))
            throw failure("Parent tier limit: " + PlayerCombat.ceiling(body.getUUID()).wire());
        return tier.wire();
    }

    @Fn("Replace child restrictions and stop current work. In order: name, break_blocks, place_blocks, pickup, combat, commands. False denies, true uses normal permissions. Any restriction also disables commands. Admin suspends restrictions. any_player overrides break restrictions.")
    public static List<String> configure(ServerCall call, Rules rule) {
        var child = child(call.her(), rule.name());
        var deny = new HashSet<String>();
        if (!rule.break_blocks()) deny.add("break");
        if (!rule.place_blocks()) deny.add("place");
        if (!rule.pickup()) deny.add("pickup");
        if (!rule.combat()) deny.add("combat");
        if (!rule.commands() || !deny.isEmpty()) deny.add("commands");
        halt(call.her(), child);
        Abilities.restrict(child, deny);
        return Abilities.limits(child.getUUID()).stream().sorted().toList();
    }

    @Fn("Stop and take your child offline, keeping its registry entry, inventory, profile and parent link.")
    public static boolean dismiss(ServerCall call, Name args) {
        var child = child(call.her(), args.name());
        var server = child.level().getServer();
        halt(call.her(), child);
        Companions.dormant(server, child);
        return NumenPlayer.findByUuid(server, child.getUUID()) == null;
    }

    private static boolean safeStanding(NumenPlayer body) {
        var level = body.level();
        var pos = body.blockPosition();
        if (!level.isInWorldBounds(pos) || !level.isInWorldBounds(pos.above())
                || !level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos)) {
            return false;
        }
        var box = body.getBoundingBox();
        if (!level.noCollision(body, box)) return false;
        // Must have solid collision support under the actual bounding box (supports edge standing).
        if (level.noCollision(body, box.move(0, -0.05, 0))) return false;
        var scan = box.inflate(0.0, 0.05, 0.0);
        for (BlockPos cell : BlockPos.betweenClosed(
                net.minecraft.util.Mth.floor(scan.minX), net.minecraft.util.Mth.floor(scan.minY), net.minecraft.util.Mth.floor(scan.minZ),
                net.minecraft.util.Mth.floor(scan.maxX), net.minecraft.util.Mth.floor(scan.maxY), net.minecraft.util.Mth.floor(scan.maxZ))) {
            if (!level.hasChunkAt(cell)) continue;
            var state = level.getBlockState(cell);
            if (state.is(Blocks.LAVA) || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)
                    || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CACTUS)
                    || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)) {
                return false;
            }
        }
        return true;
    }

    private static BlockPos recallLanding(NumenPlayer body) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        var origin = body.position();
        for (BlockPos cand : BlockPos.withinManhattan(body.blockPosition(), 2, 2, 2)) {
            if (!safe(body, cand, body)) continue;
            double dist = cand.getCenter().distanceToSqr(origin);
            if (dist < bestDist) {
                bestDist = dist;
                best = cand.immutable();
            }
        }
        return best;
    }

    @Fn("Recall your dormant child by name, without creating or rebinding anything.")
    public static Pending<String> recall(ServerCall call, Name args) {
        var parent = call.her();
        var server = parent.level().getServer();
        var matches = CompanionRegistry.get(server).ownedBy(parent.getOwnerUuid()).stream()
                .filter(row -> row.getValue().name().equalsIgnoreCase(args.name())
                        && AgentAccess.controls(parent, row.getKey())).toList();
        if (matches.size() != 1) throw failure("Expected one linked child with that name.");
        var id = matches.getFirst().getKey();
        var online = server.getPlayerList().getPlayerByName(args.name());
        if (online != null) throw failure(online.getUUID().equals(id) ? "Child is already online." : "Child name already in use.");
        Pending<String> pending = Pending.create();
        if (!Companions.respawn(server, id, arrival -> {
            var body = arrival.body();
            if (body == null) {
                pending.fail(failure(arrival.refusal() == null ? "Recall failed." : arrival.refusal().getString()));
                return;
            }
            boolean fresh = incomplete.contains(id);
            if (parent.isRemoved() || !parent.isAlive() || !AgentAccess.controls(parent, body)
                    || fresh && parent.level() != body.level()) {
                Companions.dormant(server, body);
                pending.fail(failure("Recall no longer authorized. Same child kept offline."));
                return;
            }
            if (fresh) {
                var pos = landing(parent, body);
                if (pos == null || !safe(body, pos, body)) {
                    Companions.dormant(server, body);
                    pending.fail(failure("Recall unsafe near parent " + parent.blockPosition().toShortString()
                            + ". Same child kept offline."));
                    return;
                }
                body.teleportTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            } else if (!safeStanding(body)) {
                var relocated = recallLanding(body);
                if (relocated == null) {
                    var at = body.blockPosition().toShortString();
                    Companions.dormant(server, body);
                    pending.fail(failure("Recall unsafe at " + at
                            + " (no safe landing within 2 blocks). Same child kept offline."));
                    return;
                }
                body.teleportTo(relocated.getX() + 0.5, relocated.getY(), relocated.getZ() + 0.5);
            }
            incomplete.remove(id);
            Abilities.refresh(body);
            pending.complete(id.toString());
        })) throw failure("Child no longer registered.");
        return pending;
    }

    private static void requireDirect(NumenPlayer parent) {
        if (!Abilities.live(parent).canDirectDelegate()) {
            throw new ApiError(ErrorKind.DENIED,
                    "Direct Lua control requires Creative mode or OP/admin permission. Use mode='autonomous' with strata.subagent.tell/report.",
                    null);
        }
    }

    private static NumenPlayer child(NumenPlayer parent, String name) {
        if (parent.level().getServer().getPlayerList().getPlayerByName(name) instanceof NumenPlayer child
                && AgentAccess.controls(parent, child)) return child;
        throw failure("No such online child of yours.");
    }

    private static void requireAdmin(NumenPlayer parent) {
        if (!AgentAccess.enabled(parent)) throw failure("Ask a human admin for /numen strata admin "
                + parent.getScoreboardName() + " on. Permission rules cannot grant this.");
    }

    private static ApiError failure(String text) {
        return new ApiError(ErrorKind.FAILED, text, null);
    }
}
