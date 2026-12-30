package com.strata.agent;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Classifies vanilla MC cleanup/no-op command failures (0 matching targets or 0 changes)
 * so numen.mc.run can return result=0 with output instead of throwing an error that aborts Lua.
 */
public final class McCleanupPolicy {
    private static final Pattern SELECTOR = Pattern.compile("\\s@[eaprs](?:\\[|\\s|$)");

    private McCleanupPolicy() {}

    public static boolean isEmptyCleanupNoOp(String rawCommand, List<String> output) {
        if (rawCommand == null || output == null || output.isEmpty()) return false;
        String trimmed = rawCommand.strip();
        if (trimmed.startsWith("/")) trimmed = trimmed.substring(1).strip();
        if (trimmed.isEmpty()) return false;

        String[] parts = trimmed.split("\\s+");
        if (parts.length == 0) return false;
        String root = parts[0].toLowerCase(Locale.ROOT);
        if (root.startsWith("minecraft:")) {
            root = root.substring("minecraft:".length());
        }

        String joined = String.join("\n", output);
        boolean hasSelector = hasSelector(trimmed);

        return switch (root) {
            case "clear" -> joined.contains("No items were found")
                    || joined.contains("没有在玩家")
                    || (hasSelector && isNoEntityOrPlayer(joined));
            case "effect" -> parts.length >= 2 && parts[1].equalsIgnoreCase("clear")
                    && (joined.contains("Target has no effects to remove")
                    || joined.contains("Target doesn't have the requested effect")
                    || joined.contains("目标没有可移除的效果")
                    || joined.contains("目标没有该效果")
                    || (hasSelector && isNoEntityOrPlayer(joined)));
            case "kill" -> hasSelector && isNoEntityOrPlayer(joined);
            case "fill" -> joined.contains("No blocks were filled") || joined.contains("没有方块被填充");
            case "clone" -> joined.contains("No blocks were cloned") || joined.contains("没有方块被复制");
            case "tag" -> parts.length >= 3 && parts[2].equalsIgnoreCase("remove")
                    && (joined.contains("Target does not have this tag") || joined.contains("目标没有该标签"));
            case "team" -> parts.length >= 2 && parts[1].equalsIgnoreCase("empty")
                    && (joined.contains("That team is already empty") || joined.contains("该队伍已是空的"));
            default -> false;
        };
    }

    private static boolean hasSelector(String command) {
        return SELECTOR.matcher(command).find();
    }

    private static boolean isNoEntityOrPlayer(String text) {
        return text.contains("No entity was found")
                || text.contains("No player was found")
                || text.contains("未找到实体")
                || text.contains("未找到玩家");
    }
}
