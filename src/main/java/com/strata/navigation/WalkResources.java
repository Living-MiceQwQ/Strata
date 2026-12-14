package com.strata.navigation;

import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.nav.ThrowawayBlocks;
import com.dwinovo.numen.pathing.plan.Edit;
import com.dwinovo.numen.pathing.search.Route;
import com.dwinovo.numen.pathing.search.SearchResult;
import com.dwinovo.numen.pathing.spec.BlockBans;
import com.dwinovo.numen.pathing.spec.RouteSpec;
import com.google.common.collect.MapMaker;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.FallingBlock;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

/** A recovered door is reusable, whereas each seal or bridge spends a block. */
public record WalkResources(int blocks, boolean door) {
    public record Option<T>(double ticks, WalkResources need, T plan) {}

    static WalkResources carried(NumenPlayer player) {
        int available = 0;
        for (var item : ThrowawayBlocks.factory()) {
            if (item instanceof BlockItem block && !(block.getBlock() instanceof FallingBlock)) {
                available += player.getInventory().countItem(item);
            }
        }
        var door = DoorSupport.inBag(player);
        boolean recoverable = door != null && (player.isCreative() || !door.defaultBlockState().requiresCorrectToolForDrops()
                || player.getOffhandItem().isCorrectToolForDrops(door.defaultBlockState())
                || player.getInventory().getNonEquipmentItems().stream()
                        .anyMatch(stack -> stack.isCorrectToolForDrops(door.defaultBlockState())));
        return new WalkResources(available, recoverable);
    }

    static int spent(Route route) {
        return (int) route.edits().stream().filter(Edit.Place.class::isInstance).count();
    }

    public <T> Option<T> select(List<Option<T>> options) {
        return options.stream().min(Comparator
                .<Option<T>, Boolean>comparing(o -> o.need.blocks > blocks || o.need.door && !door)
                .thenComparingDouble(Option::ticks).thenComparingInt(o -> o.need.blocks)
                .thenComparing(o -> o.need.door)).orElse(null);
    }

    public String missingFrom(WalkResources pack) {
        var out = new StringJoiner(", ");
        int gap = Math.max(0, blocks - pack.blocks);
        if (gap > 0) out.add(gap + (gap == 1 ? " building block" : " building blocks"));
        if (door && !pack.door) out.add("1 door");
        return out.toString();
    }

    public static boolean incomplete(SearchResult.Stop stop) {
        return switch (stop) {
            case TIME, UNLOADED, BUDGET, CANCELLED, SEGMENT -> true;
            default -> false;
        };
    }

    // Use Numen's (position, air band, expenditure) key for the stock-limited second pass.
    // Normal edit budgets (which count both digs and placements) must keep their original meaning.
    private static final Map<BlockBans, Boolean> STOCK = new MapMaker().weakKeys().makeMap();

    static RouteSpec limit(RouteSpec spec, int count) {
        var marker = spec.bans().plus(BlockBans.EMPTY);
        STOCK.put(marker, true);
        return spec.edit().bans(marker).alterBudget(count).build();
    }

    public static boolean limitsStock(RouteSpec spec) {
        return spec.budgeted() && STOCK.containsKey(spec.bans());
    }
}
