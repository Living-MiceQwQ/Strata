package com.strata.pickup;

import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.api.sdk.Example;
import com.dwinovo.numen.api.sdk.Fn;
import com.dwinovo.numen.api.sdk.Omitted;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Model interface for persistent, per-companion inventory goals. */
public final class PickupNeeds {
    private static final int PAGE_SIZE = 16;

    private PickupNeeds() {}

    public static void register(NumenApi numen) {
        PickupSources.register();
        numen.registerEventType(PickupDecisions.EVENT, false);
        PickupDecisions.events = numen;
        numen.api("needs", "Automatic pickup within 8 blocks and from your kills and mining. "
                + "Requested mining and kill drops bypass needs. Clearance and defense drops respect them.", PickupNeeds.class);
    }

    public static PickupList of(NumenPlayer body) {
        return body.state(PickupList.class, PickupList::new);
    }

    public record Entry(@Doc("Item ID.") String item, @Doc("Target amount in inventory, -1 unlimited, 0 disabled.") int count,
                        @Doc("Higher priorities are picked first.") int priority) {}

    public record Page(@Doc("Page number, starting at 1.") @Omitted("first page") Optional<Integer> page) {}
    public record Results(int page, int pages, List<Entry> items) {}

    @Fn("List enabled item goals in pages of 16.")
    @Example("strata.needs.list({page = 1})")
    public static Results list(ServerCall call, Page args) {
        var needs = of(call.her());
        int page = args.page().orElse(1);
        List<Entry> items = new ArrayList<>();
        int total = 0;
        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR || !needs.rule(item).wants(0)) continue;
            if (total / PAGE_SIZE + 1 == page) items.add(entry(needs, item));
            total++;
        }
        int pages = Math.max(1, Math.ceilDiv(total, PAGE_SIZE));
        if (page < 1 || page > pages) {
            throw new ApiError(ErrorKind.BAD_ARGUMENT, "Use a page between 1 and " + pages, null);
        }
        return new Results(page, pages, items);
    }

    public record Decision(@Doc("Pickup request token.") String request, @Doc("Approve this drop.") boolean allow) {}

    @Fn("Answer a pending pickup request. Routes over 15 seconds or with unknown total cost require approval.")
    @Example("strata.needs.decide('token', true)")
    public static String decide(ServerCall call, Decision args) {
        return PickupDecisions.of(call.her()).decide(call.her(), args.request(), args.allow());
    }

    public record Named(@Doc("Item ID.") Item item) {}
    public record Change(@Doc("Item ID.") Item item,
                         @Doc("Target quantity. -1 means unlimited, 0 disables.") @Omitted("keep target or enable unlimited")
                         Optional<Integer> count,
                         @Doc("Larger priorities win.") @Omitted("keep priority, default 0") Optional<Integer> priority) {}

    public record Stock(String item, int count, int priority, int carried, int storage_capacity, String reason) {}

    @Fn("Goal, carried count and additional storage for the default item. Custom components may stack differently.")
    @Example("strata.needs.get('bread')")
    public static Stock get(ServerCall call, Named args) {
        var goal = entry(of(call.her()), args.item());
        var sample = args.item().getDefaultInstance();
        int carried = 0, room = 0;
        for (var stack : call.her().getInventory().getNonEquipmentItems()) {
            if (stack.isEmpty()) room += sample.getMaxStackSize();
            else if (stack.is(args.item())) {
                carried += stack.getCount();
                if (net.minecraft.world.item.ItemStack.isSameItemSameComponents(stack, sample))
                    room += Math.max(0, stack.getMaxStackSize() - stack.getCount());
            }
        }
        String reason = goal.count() == 0 ? "disabled" : goal.count() > 0 && carried >= goal.count()
                ? "goal_met" : room == 0 ? "full" : "wanted";
        return new Stock(goal.item(), goal.count(), goal.priority(), carried, room, reason);
    }

    @Fn("Add or change an automatic pickup goal. Stops detours when inventory reaches the target.")
    @Example("strata.needs.set('cobblestone', {count = 64, priority = 5})")
    public static Entry set(ServerCall call, Change args) {
        var list = of(call.her());
        var old = list.rule(args.item());
        int count = args.count().orElse(old.count() == 0 ? -1 : old.count());
        if (count < -1 || args.item() == Items.AIR) {
            throw new ApiError(ErrorKind.BAD_ARGUMENT, "Choose a real item and a target amount of -1 or greater", null);
        }
        list.set(args.item(), count, args.priority().orElse(old.priority()));
        return entry(list, args.item());
    }

    @Fn("Stop pursuing this item, including a default goal.")
    @Example("strata.needs.remove('bow')")
    public static void remove(ServerCall call, Named args) {
        of(call.her()).remove(args.item());
    }

    @Fn("Restore all default pickup goals for this companion.")
    public static void reset(ServerCall call) {
        of(call.her()).reset();
    }

    private static Entry entry(PickupList list, Item item) {
        var rule = list.rule(item);
        return new Entry(BuiltInRegistries.ITEM.getKey(item).toString(), rule.count(), rule.priority());
    }
}
