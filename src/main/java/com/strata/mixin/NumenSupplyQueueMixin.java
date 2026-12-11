package com.strata.mixin;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.strata.survival.SupplyInbox;
import com.strata.survival.SurvivalSupplies;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;

@Mixin(value = EventQueue.class, remap = false)
abstract class NumenSupplyQueueMixin implements SupplyInbox {
    @Shadow @Final private List<EventQueue.Entry> entries;
    @Shadow @Final private EventQueue.Journal journal;

    @Override
    public boolean strata$refreshSupplies(EventQueue.Entry latest) {
        boolean found = false;
        for (var pending = entries.listIterator(); pending.hasNext();) {
            EventQueue.Entry entry = pending.next();
            if (!SurvivalSupplies.EVENT.equals(entry.type())) {
                continue;
            }
            if (found || latest == null) {
                pending.remove();
            } else {
                pending.set(new EventQueue.Entry(latest.type(), latest.text(), latest.ts(), false, null, entry.id()));
            }
            found = true;
        }
        if (found) {
            journal.save(entries);
        }
        return found;
    }
}
