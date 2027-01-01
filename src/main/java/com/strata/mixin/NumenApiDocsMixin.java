package com.strata.mixin;

import com.dwinovo.numen.api.sdk.ApiDocs;
import com.dwinovo.numen.api.sdk.ApiFunction;
import com.dwinovo.numen.api.sdk.ApiRegistry;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.strata.api.NativeLuaEntries;
import com.strata.api.WorkLuaEntries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.dwinovo.numen.api.script.Modules;
import com.strata.agent.AbilityDocs;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.List;
import java.util.Map;

@Mixin(value = ApiDocs.class, remap = false)
abstract class NumenApiDocsMixin {
    @Inject(method = "offered", at = @At("RETURN"), cancellable = true)
    private static void strata$unifiedWorkGroups(Modules modules, CallbackInfoReturnable<List<ApiRegistry.Group>> callback) {
        callback.setReturnValue(callback.getReturnValue().stream().map(WorkLuaEntries::documentedGroup)
                .map(g -> AbilityDocs.filter(g, modules)).filter(java.util.Objects::nonNull).toList());
    }

    @ModifyExpressionValue(method = "help", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/api/sdk/ApiRegistry;group(Ljava/lang/String;)Lcom/dwinovo/numen/api/sdk/ApiRegistry$Group;"))
    private static ApiRegistry.Group strata$unifiedWorkGroupHelp(ApiRegistry.Group group, @Local(argsOnly = true) Modules modules) {
        var full = WorkLuaEntries.documentedGroup(group);
        var filtered = AbilityDocs.filter(full, modules);
        return filtered == null ? full : filtered;
    }

    @Inject(method = "index", at = @At("HEAD"), cancellable = true)
    private static void strata$index(Modules modules, CallbackInfoReturnable<String> ci) {
        var profile = AbilityDocs.of(modules);
        if (profile != null && (profile.creative() || profile.spectator()))
            ci.setReturnValue(AbilityDocs.creativeIndex(modules));
    }

    @Inject(method = "index", at = @At("RETURN"), cancellable = true)
    private static void strata$slimSurvivalIndex(Modules modules, CallbackInfoReturnable<String> ci) {
        var profile = AbilityDocs.of(modules);
        if (profile != null && !profile.creative() && !profile.spectator() && ci.getReturnValue() != null) {
            ci.setReturnValue(com.strata.agent.StrataPrompts.slimSurvivalApiIndex(ci.getReturnValue()));
        }
    }

    @Inject(method = "help", at = @At("RETURN"), cancellable = true)
    private static void strata$help(String name, Modules modules, CallbackInfoReturnable<String> ci) {
        var profile = AbilityDocs.of(modules);
        if (profile == null || name == null) return;
        if (name.equals("Cells")) {
            ci.setReturnValue("Cells: list of {x,y,z,name} (prefer generating with numen.shape: cyl, hcyl, cuboid, sphere, walls, union, minus, flip, rotate). Coordinates are absolute. Air clears in creative edits.");
            return;
        }
        String text = ci.getReturnValue();
        var group = ApiRegistry.group(name);
        if (group != null && AbilityDocs.filter(group, modules) == null
                && !group.hidden() && com.dwinovo.numen.api.plugin.ClientMods.offered(modules.companion(), group.namespace())) {
            text = "Known group, omitted for this body. Query exact names for conditions: "
                    + group.functions().stream().map(ApiFunction::fullName).collect(java.util.stream.Collectors.joining(", "));
        }
        if (text == null) return;
        if (ApiRegistry.function(name) != null && !profile.available(name))
            text = profile.explain(name) + "\n" + text;
        String advice = switch (name) {
            case "strata.plan.start" -> "Supported jobs: " + com.strata.api.InFlight.publicJobs() + ".";
            case "numen.status.self", "Self" -> "Use equipped, can_eat and storage_free before interfering with routine gear, eating or pickup. Use numen.inv.count(id) for quantity or numen.inv.items() for stacks.";
            case "numen.build.place" -> "Check completed/requested. For remaining work use numen.build.diff (up to 16 dig samples). Clear only confirmed obstructions with strata.work.dig.";
            case "numen.scan.block" -> "Inspect one cell. Use numen.shape.read(cells) or numen.shape.matching(cells,mask) for known areas.";
            case "numen.scan.blocks" -> "Use one ID list, e.g. numen.scan.blocks({'obsidian','chest'},{radius=16}). Clusters are sorted nearest-first; each includes counts and nearest_by_id. Fluid clusters (water/lava) also include source_count and source_pos (level=0, open-air preferred). Avoid mixing common terrain blocks in large radii; scan rare targets separately.";
            case "numen.scan.entities" -> "For hostiles use numen.scan.entities('hostile',{radius=16}). Max radius 256 (loaded chunks only). Threat counts cover observed entities only.";
            case "numen.scan.container" -> "Unopened loot is estimated when safe. Unknown contents require normal access. Use numen.inv.fetch to take items.";
            case "numen.inv.count" -> "Counts the 36 pack and hotbar slots. For equipment read numen.status.self().equipped.";
            case "numen.inv.trade" -> "Checks price before each exchange.";
            case "numen.inv.smelt" -> "Use mode='load' to return immediately; check deposited, eta_ticks and status ('loaded'/'partial_load'). Collect output with numen.inv.fetch.";
            case "numen.gear.wear" -> "Check self.equipped first. Use only to change a slot deliberately.";
            case "numen.permission.allow", "numen.permission.remove" -> "Changing owner permission rules ALWAYS requires human owner confirmation (agents, including OP4/admin, cannot self-approve rule edits).";
            case "strata.move.travel" -> "Survival travel chooses ground or elytra automatically. Flying requires twice the estimated wear and rockets plus 10 usable durability and 8 rockets in reserve. With a comparable ground route the flight must save at least 200 ticks and 15%. May deploy one carried plain boat on a clear crossing with a verified landing, leaving it there. Optional opts={y_range={min=60,max=80}} enforces an inclusive feet Y-band on foot (leaves band -> left_y_range). For a loaded portal use numen.move.cross(entrance, expected_dimension).";
            case "numen.inv.make" -> "Supports single item or batch list {{item,count},...} in ONE window, optional {pickup_table=true} to reclaim a temporary table, and auto-clears 1 ordinary block if cramped. Check batch_items/station first with numen.inv.requirements(item).";
            case "numen.inv.store", "numen.inv.fetch" -> "Pass a list {{item='a'},{item='b',count=2}} to move multiple items in ONE container window instead of looping.";
            case "numen.use.hit" -> "Single deliberate press. Use strata.vex.attack for sustained combat. Unsafe crystal hits are rejected.";
            case "numen.use.block" -> "Set opts.item if needed after travel (no manual gear.hold required). Empty changes report specific reasons when known: obstructed, not_fluid_source, fluid_not_scooped, target_is_air.";
            case "numen.use.sleep" -> "Check sleeping and spawn_at_bed separately (error.data on refusal). Wait for nightfall instead of polling.";
            case "numen.inv.eat" -> "Eats food or drinks consumables (potions, milk, honey). Routine eating is automatic; auto-eat never drinks potions or milk.";
            case "strata.vex.attack" -> "Approach and weapon choice included. After pursuit_deferred let self-defense watch for the target.";
            case "strata.needs.decide" -> "Approval queues a recheck. Verify actual collection before counting items.";
            case "numen.mc.run" -> "Vanilla cleanup/no-op commands with 0 matching targets or changes (clear, effect clear, kill @..., fill, clone, tag remove, team empty) return result=0 with their output instead of throwing.";
            case "strata.creative.build", "strata.creative.preview" -> "Up to 16384 cells. Huge uniform fills/clears (up to 32768 blocks): numen.mc.run('fill ...'). Geometric batches (zero Lua loops): strata.creative.shapes. Custom blueprints: generate Cells with numen.shape.";
            case "strata.creative.shapes" -> "Server-side geometry batch up to 16384 distinct cells (later ops win). Kinds: box/cuboid/walls ({from,to,thickness}), cyl/hcyl ({center,radius|rx,rz,height,thickness}), sphere/hsphere ({center,radius|rx,ry,rz,thickness}). Options: {preview=true, bounds={from,to}}. Call await(p.id,30).";
            default -> "";
        };
        if (!advice.isEmpty() && profile.callable(name)) text = advice + "\n" + text;
        if (name.equals("strata.vex.attack") || name.equals("strata.vex"))
            text = "Player targets require server PvP and team permission. Creative and spectator targets are immune. "
                    + "This agent's pvp_tier: no_players protects all players and companions, other_players protects owner and same-owner companions, "
                    + "any_player also allows owner targets and unrestricted block breaking. Automatic crystals require blast permissions.\n" + text;
        if (name.equals("strata.move.travel") || name.equals("strata.move")) {
            text = text
                    .replace("function strata.move.travel(where, distance)", "function strata.move.travel(where, distance, opts)")
                    .replace("---@return Walked\nfunction strata.move.travel(where, distance, opts)",
                            "---@param opts? {y_range?: {min: integer, max: integer}} Optional inclusive feet Y-band on foot.\n---@return Walked\nfunction strata.move.travel(where, distance, opts)");
        }
        if (name.equals("numen.module.save") || name.equals("numen.module"))
            text = "Saves are world-local. Document parameters and world assumptions in the summary. Use saved code in the next program. See strata.library for session and explicit sharing.\n" + text;
        ci.setReturnValue(text);
    }

    @ModifyVariable(method = "help", at = @At("HEAD"), argsOnly = true)
    private static String strata$unifiedWorkHelp(String name) {
        return WorkLuaEntries.helpName(name);
    }

    @Inject(method = "library(Lcom/dwinovo/numen/api/script/Modules;)Ljava/util/Map;", at = @At("RETURN"), cancellable = true)
    private static void strata$unifiedWorkModules(Modules modules, CallbackInfoReturnable<Map<String, ?>> callback) {
        var profile = AbilityDocs.of(modules);
        var library = WorkLuaEntries.documentedLibrary(callback.getReturnValue());
        if (profile != null) library.keySet().removeIf(name -> !profile.callable(name));
        callback.setReturnValue(library);
    }

    @ModifyExpressionValue(method = "metadata", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/api/sdk/ApiRegistry;functions()Ljava/util/List;"))
    private static List<ApiFunction> strata$unifiedWorkMetadata(List<ApiFunction> functions) {
        return WorkLuaEntries.documentedFunctions(functions).stream()
                .filter(f -> !NativeLuaEntries.retired(f.fullName())).toList();
    }

    @Inject(method = {"index", "help", "stubs"}, at = @At("RETURN"), cancellable = true)
    private static void strata$updateExamples(CallbackInfoReturnable<String> callback) {
        if (callback.getReturnValue() == null) return;
        callback.setReturnValue(NativeLuaEntries.updateModelReferences(callback.getReturnValue())
                .replace("To cross a long way on the elytra, `strata.move.travel` does the whole trip: it takes off, steers, fires the rockets and lands.",
                        "Use strata.move.travel for trips. It chooses whether to fly and handles the landing.")
                .replace("Only when you may fly (creative)", "Only when the server grants flight")
                .replace("Stand where you are for a number of seconds, then go on.",
                        "Wait for a number of seconds before continuing this program.")
                .replace("It holds your body like any job: your owner's stop ends it early, and a stopped wait raises interrupted. "
                                + "Up to 600 seconds; for longer, numen.task.timer reminds you without standing still.",
                        "The body remains available. A stopped wait raises interrupted. Use numen.task.timer for reminders over 600 seconds."));
    }

}
