package com.strata.navigation;

import com.dwinovo.numen.api.entity.BodyAction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Collapses repeated hotbar switches for the same damageable tool/item across an entire
 * trip action list, ignoring slot changes and per-tick durability decrements.
 */
public final class NavActionFolder {

    private NavActionFolder() {}

    /** Pure key for grouping identical damageable stacks ignoring only damage value. */
    public record ToolKey(Object item, int componentHash, int from, int to) {}

    /** Pure summary record for JVM unit testing without requiring a Minecraft registry. */
    public record SwitchEvent(Object item, int nonDamageComponents, int remainingDurability, int maxDurability,
                              String label) {}

    public static List<String> foldRawSwitches(List<SwitchEvent> events) {
        record Group(SwitchEvent first, int[] countAndLastRem) {}
        Map<String, Group> groups = new LinkedHashMap<>();
        List<String> order = new ArrayList<>();
        for (SwitchEvent ev : events) {
            if (ev.maxDurability() <= 0) {
                order.add(ev.label());
                continue;
            }
            String key = ev.item() + "#" + ev.nonDamageComponents();
            Group g = groups.get(key);
            if (g == null) {
                groups.put(key, new Group(ev, new int[]{1, ev.remainingDurability()}));
                order.add("\0KEY:" + key);
            } else {
                g.countAndLastRem()[0]++;
                g.countAndLastRem()[1] = ev.remainingDurability();
            }
        }
        List<String> out = new ArrayList<>(order.size());
        for (String token : order) {
            if (!token.startsWith("\0KEY:")) {
                out.add(token);
                continue;
            }
            Group g = groups.get(token.substring(5));
            int count = g.countAndLastRem()[0];
            if (count == 1) {
                out.add(g.first().label());
            } else {
                out.add(g.first().label() + " (" + count + " times, durability "
                        + g.first().remainingDurability() + " to " + g.countAndLastRem()[1] + ")");
            }
        }
        return out;
    }

    public static String fold(List<BodyAction> actions, Function<List<BodyAction>, String> nativeFormat) {
        if (actions.size() < 2) {
            return nativeFormat.apply(actions);
        }
        record HeldGroup(BodyAction.Held first, ItemStack template, int[] countAndLastRem) {}
        List<HeldGroup> damageableGroups = new ArrayList<>();
        List<Object> outputOrder = new ArrayList<>();

        for (BodyAction action : actions) {
            if (action instanceof BodyAction.Held held && held.stack().isDamageableItem()) {
                ItemStack copy = held.stack().copy();
                int rem = copy.getMaxDamage() - copy.getDamageValue();
                copy.remove(DataComponents.DAMAGE);
                HeldGroup matched = null;
                for (HeldGroup existing : damageableGroups) {
                    if (existing.first().item() == held.item()
                            && ItemStack.isSameItemSameComponents(existing.template(), copy)) {
                        matched = existing;
                        break;
                    }
                }
                if (matched == null) {
                    HeldGroup created = new HeldGroup(held, copy, new int[]{1, rem});
                    damageableGroups.add(created);
                    outputOrder.add(created);
                } else {
                    matched.countAndLastRem()[0]++;
                    matched.countAndLastRem()[1] = rem;
                }
            } else {
                outputOrder.add(action);
            }
        }

        boolean anyFolded = false;
        for (HeldGroup g : damageableGroups) {
            if (g.countAndLastRem()[0] > 1) {
                anyFolded = true;
                break;
            }
        }
        if (!anyFolded) {
            return nativeFormat.apply(actions);
        }

        List<String> parts = new ArrayList<>();
        List<BodyAction> run = new ArrayList<>();
        for (Object item : outputOrder) {
            if (item instanceof BodyAction plain) {
                run.add(plain);
            } else {
                if (!run.isEmpty()) {
                    parts.add(nativeFormat.apply(run));
                    run.clear();
                }
                HeldGroup g = (HeldGroup) item;
                String base = nativeFormat.apply(List.of(g.first()));
                int count = g.countAndLastRem()[0];
                if (count == 1) {
                    parts.add(base);
                } else {
                    int firstRem = g.first().stack().getMaxDamage() - g.first().stack().getDamageValue();
                    parts.add(base + " (" + count + " times, durability " + firstRem + " to " + g.countAndLastRem()[1] + ")");
                }
            }
        }
        if (!run.isEmpty()) {
            parts.add(nativeFormat.apply(run));
        }
        return String.join(", ", parts);
    }
}
