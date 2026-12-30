package com.strata.agent;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.ConsentDesk;
import com.dwinovo.numen.api.permission.ConsentItem;
import com.dwinovo.numen.api.permission.Permission;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.permission.Verb;
import com.dwinovo.numen.permission.Verdict;
import com.strata.StrataMod;
import net.minecraft.server.level.ServerPlayer;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Monotonic consent delegation: a parent agent may only approve child requests
 * that lie within the subset of permissions already held by that parent.
 * Rule edits, PvP, and privileged server commands always escalate to the human owner.
 */
public final class ConsentDelegation {
    private static final Set<String> DANGEROUS_COMMANDS = Set.of(
            "numen", "op", "deop", "stop", "whitelist", "ban", "ban-ip", "pardon", "save-off"
    );

    private ConsentDelegation() {}

    public static boolean isRuleEdit(ServerCall call, ConsentItem item) {
        if (call != null && call.fn() != null && call.fn().startsWith("numen.permission.")) {
            return true;
        }
        if (item == null) return false;
        String cause = item.cause();
        return cause != null && cause.toLowerCase(Locale.ROOT).contains("changes the owner's rules");
    }

    public static boolean isRuleEdit(String fn, String cause) {
        if (fn != null && fn.startsWith("numen.permission.")) {
            return true;
        }
        return cause != null && cause.toLowerCase(Locale.ROOT).contains("changes the owner's rules");
    }

    public static boolean isDangerousCommand(Action action) {
        if (action == null || action.kind() != Verb.COMMAND) return false;
        Action.CommandLine command = action.command();
        if (command == null) return false;
        String root = command.root();
        if (root == null || root.isBlank()) {
            String line = command.line();
            if (line == null) return false;
            String trimmed = line.strip();
            if (trimmed.startsWith("/")) trimmed = trimmed.substring(1);
            int sp = trimmed.indexOf(' ');
            root = sp < 0 ? trimmed : trimmed.substring(0, sp);
        }
        return DANGEROUS_COMMANDS.contains(root.toLowerCase(Locale.ROOT));
    }

    public static boolean childRestrictedFor(UUID childId, Verb verb) {
        if (childId == null || verb == null) return false;
        Set<String> denied = Abilities.limits(childId);
        if (denied.isEmpty()) return false;
        return switch (verb) {
            case BREAK -> denied.contains("break");
            case PLACE -> denied.contains("place");
            case COMMAND -> denied.contains("commands");
            case ATTACK -> denied.contains("combat");
            default -> false;
        };
    }

    /**
     * Decide whether an authorized online parent agent can monotonically approve a child's ASK verdict.
     * Never approves PvP (governed by PlayerCombat), dangerous commands, or actions denied by the child's own limits.
     */
    public static boolean parentCanApproveAction(NumenPlayer child, Action action) {
        if (child == null || action == null) return false;
        if (action.kind() == Verb.ATTACK && action.entity() instanceof ServerPlayer) return false;
        if (isDangerousCommand(action)) return false;
        if (childRestrictedFor(child.getUUID(), action.kind())) return false;

        NumenPlayer parent = onlineParent(child);
        if (parent == null) return false;

        Verdict parentVerdict = Permission.gateFor(parent).judge(action, parent.level());
        if (parentVerdict.kind() == Verdict.Kind.ALLOW) {
            StrataMod.LOG.info("[strata-consent] parent {} monotonically approved {} for child {}",
                    parent.getScoreboardName(), action.kind(), child.getScoreboardName());
            return true;
        }
        return false;
    }

    /**
     * Decide whether an SDK consent request (rule edits, unknown menus, etc.) can be satisfied
     * without prompting the real human owner. Rule edits ALWAYS escalate to the human owner.
     */
    public static boolean parentCanApproveConsent(ServerCall call, ConsentItem item) {
        if (call == null) return false;
        if (isRuleEdit(call, item)) return false;
        NumenPlayer actor = call.her();
        if (actor == null) return false;
        if (AgentAccess.enabled(actor)) return true;

        NumenPlayer parent = onlineParent(actor);
        if (parent == null) return false;
        if (item != null && childRestrictedFor(actor.getUUID(), item.kind())) return false;

        if (item != null && ConsentDesk.of(parent).granted().stream().anyMatch(g -> g.covers(item))) {
            StrataMod.LOG.info("[strata-consent] parent {} grant covered consent {} for child {}",
                    parent.getScoreboardName(), item.kind(), actor.getScoreboardName());
            return true;
        }
        if (AgentAccess.enabled(parent) && (item == null || item.kind() != Verb.COMMAND)) {
            StrataMod.LOG.info("[strata-consent] admin parent {} approved non-rule consent {} for child {}",
                    parent.getScoreboardName(), item == null ? "generic" : item.kind(), actor.getScoreboardName());
            return true;
        }
        return false;
    }

    private static NumenPlayer onlineParent(NumenPlayer child) {
        UUID parentId = AgentAccess.parentOf(child);
        if (parentId == null) return null;
        var player = child.level().getServer().getPlayerList().getPlayer(parentId);
        if (player instanceof NumenPlayer parent && AgentAccess.controls(parent, child)) {
            return parent;
        }
        return null;
    }
}
