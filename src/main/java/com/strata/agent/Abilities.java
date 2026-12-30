package com.strata.agent;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.platform.Services;
import com.dwinovo.numen.api.task.CompanionTickDispatcher;
import com.strata.api.PlanApi;
import com.strata.tactics.CombatEngagement;
import com.strata.tactics.VexDriver;
import com.strata.tactics.VexOrderTask;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Only immutable snapshots cross from the tick thread to prompt and help workers. */
public record Abilities(boolean creative, boolean spectator, boolean fly, boolean glide, boolean master,
                        boolean admin, boolean child, Set<String> blocked) {
    private static final Map<UUID, Abilities> snapshots = new ConcurrentHashMap<>();
    private static final Map<UUID, Set<String>> limits = new ConcurrentHashMap<>();
    private static final Set<UUID> collect = ConcurrentHashMap.newKeySet();
    private static final Set<String> COMMON = Set.of("api","status","time","task","permission","scan","shape",
            "locate","mc","module","build","move","creative");
    private static final Set<String> BASIC = Set.of("api","status","time","task","scan","mc","permission");

    public static Abilities get(UUID id) { return id == null ? null : snapshots.get(id); }
    public static Set<String> limits(UUID id) {
        if (id == null) return Set.of();
        Set<String> own = limits.getOrDefault(id, Set.of());
        UUID ancestor = AgentAccess.parentOf(id);
        if (ancestor == null && !own.contains("break")) return own;
        var inherited = new java.util.HashSet<>(own);
        var seen = new java.util.HashSet<UUID>();
        while (ancestor != null && seen.add(ancestor)) {
            inherited.addAll(limits.getOrDefault(ancestor, Set.of()));
            ancestor = AgentAccess.parentOf(ancestor);
        }
        // Retain the original restrictions so demotion restores them immediately.
        if (com.strata.tactics.PlayerCombat.unrestrictedBreak(id)) inherited.remove("break");
        return Set.copyOf(inherited);
    }
    public static void restrict(NumenPlayer body, Set<String> denied) {
        limits.put(body.getUUID(), Set.copyOf(denied));
        refresh(body);
    }
    public static boolean pickup(NumenPlayer body) {
        return !body.isSpectator() && (!body.isCreative() || collect.contains(body.getUUID()))
                && (AgentAccess.enabled(body) || !limits(body.getUUID()).contains("pickup"));
    }
    public static void pickup(NumenPlayer body, boolean enabled) {
        if (enabled) collect.add(body.getUUID());
        else collect.remove(body.getUUID());
    }
    public static void clear() { WorldModules.clear(); snapshots.clear(); limits.clear(); collect.clear(); }
    public static void forget(NumenPlayer body) { WorldModules.forget(body.getUUID()); snapshots.remove(body.getUUID()); collect.remove(body.getUUID()); }
    public static Abilities live(NumenPlayer body) {
        var slot = EquipmentSlot.CHEST;
        boolean admin = AgentAccess.enabled(body);
        Set<String> restrictions = admin ? Set.of() : limits(body.getUUID());
        var denied = new java.util.HashSet<>(restrictions);
        if (!body.isPassenger()) denied.add("not_mounted");
        if (!body.isSleeping()) denied.add("awake");
        if (body.isPassenger() || body.isSleeping()) denied.add("busy");
        if (body.isInWater() || body.onGround() || body.getAbilities().flying
                || body.hasEffect(net.minecraft.world.effect.MobEffects.LEVITATION)) denied.add("no_launch");
        if (!com.strata.tactics.TacticalSettings.enabled()) denied.add("vex_disabled");
        return new Abilities(body.isCreative(), body.isSpectator(), body.getAbilities().mayfly,
                LivingEntity.canGlideUsing(body.getItemBySlot(slot), slot),
                Services.permissions().isGameMaster(body.createCommandSourceStack()),
                admin, AgentAccess.parentOf(body) != null, Set.copyOf(denied));
    }
    public static void stop(NumenPlayer body) {
        PlanApi.of(body).cancel();
        CompanionTickDispatcher.cancelFor(body);
        VexOrderTask.releaseBody(body);
        CombatEngagement.of(body).release();
        VexDriver.releaseBody(body);
        body.controls().releaseAll();
    }
    public static void refresh(NumenPlayer body) {
        var next = live(body);
        var previous = snapshots.put(body.getUUID(), next);
        if (previous == null || previous.equals(next)) return;
        if (next.creative != previous.creative || next.spectator != previous.spectator) {
            collect.remove(body.getUUID());
            stop(body);
        } else if (previous.fly && !next.fly || previous.glide && !next.glide) {
            var current = CompanionTickDispatcher.currentTaskFor(body.getUUID());
            if (current != null && !next.available(current.getToolName())) stop(body);
        }
    }
    public static void tick(MinecraftServer server) {
        com.strata.api.ChildPrograms.tick(server);
        for (var p : server.getPlayerList().getPlayers()) if (p instanceof NumenPlayer b) {
            refresh(b);
            if (b.isCreative()) {
                com.strata.api.CreativeApi.tick(b);
                com.strata.api.ObserveApi.tick(b);
            }
        }
    }
    public boolean remote() { return creative && master && !blocked.contains("commands"); }
    public boolean canDirectDelegate() { return (creative || master || admin) && !spectator; }
    public String explain(String name) {
        if (callable(name)) return "Callable by this body, subject to target and permission checks.";
        if (name.startsWith("strata.vex.") && blocked.contains("vex_disabled")) return "Vex is disabled on this server.";
        if (name.equals("strata.vex.attack") && blocked.contains("combat")) return "Combat disabled for this body.";
        if (name.startsWith("strata.subagent.")) {
            if (name.endsWith(".report")) return "Only a linked child can report.";
            if (name.endsWith(".run") || name.endsWith(".start") || name.endsWith(".parallel") || name.endsWith(".result"))
                return "Direct Lua control requires Creative mode or OP/admin permission. Use mode='autonomous' with strata.subagent.tell/report.";
            return "Selecting an arbitrary model profile requires Strata admin.";
        }
        if (name.startsWith("strata.creative.") && !name.endsWith(".pickup"))
            return "Requires creative, command access and build grants.";
        return "Unavailable for this body's mode, state or grants. Check the intended executor before dispatch.";
    }
    public boolean callable(String name) {
        // Only explicit attack orders are callable in creative mode.
        return available(name) || creative && name.equals("strata.vex.attack")
                && !blocked.contains("combat") && !blocked.contains("vex_disabled");
    }

    public boolean available(String name) {
        if (name.equals("numen.use.dismount")) return !blocked.contains("not_mounted");
        if (name.equals("numen.use.wake")) return !blocked.contains("awake");
        if (name.equals("numen.use.glide")) return glide && !creative && !spectator
                && !blocked.contains("no_launch") && !blocked.contains("busy");
        if (name.startsWith("strata.vex.") && blocked.contains("vex_disabled")) return false;
        if (blocked.contains("break") && (name.equals("numen.work.dig") || name.equals("numen.work.mine")
                || name.equals("strata.work.dig"))) return false;
        if (name.startsWith("strata.library.")) return !spectator;
        if (name.startsWith("strata.subagent.")) return switch (name) {
            case "strata.subagent.report" -> child;
            case "strata.subagent.bind", "strata.subagent.hire" -> admin;
            case "strata.subagent.run", "strata.subagent.start", "strata.subagent.parallel", "strata.subagent.result" -> canDirectDelegate();
            default -> !spectator;
        };
        if (name.startsWith("strata.observe.")) return remote();
        if (name.startsWith("strata.creative.")) {
            if (name.endsWith(".pickup")) return creative && !blocked.contains("pickup");
            return remote() && !blocked.contains("place") && !blocked.contains("break");
        }
        if (name.equals("numen.move.fly")) return fly && !spectator && !blocked.contains("busy");
        if (name.equals("numen.move.glide")) return glide && !creative && !spectator && !blocked.contains("busy");
        if (name.startsWith("numen.creative.")) return creative;
        if (name.startsWith("numen.mc.") && blocked.contains("commands")) return false;
        if (name.equals("strata.vex.attack") && blocked.contains("combat")) return false;
        if (name.startsWith("strata.needs.") && blocked.contains("pickup")) return false;
        if (name.startsWith("numen.build.place") && blocked.contains("place")) return false;
        if (!creative && !spectator) return true;
        if (name.equals("numen.inv.items") || name.equals("numen.inv.count") || name.equals("numen.inv.lookup")) return true;
        if (name.startsWith("strata.")) return false;
        if (!name.startsWith("numen.")) return true;
        String group = name.substring(6).split("\\.", 2)[0];
        if (spectator) return BASIC.contains(group);
        if (group.equals("move")) return false;
        if (name.equals("numen.build.place")) return !remote();
        if (group.equals("use")) return !remote();
        return COMMON.contains(group);
    }
}
