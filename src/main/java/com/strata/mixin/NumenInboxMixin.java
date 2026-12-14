package com.strata.mixin;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.inbox.EventQueue.Entry;
import com.dwinovo.numen.api.agent.inbox.EventQueue.Journal;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.google.gson.JsonObject;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.strata.agent.InboxGuard;
import com.strata.agent.InboxEntries;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.strata.agent.InboxJournal;
import com.strata.agent.InboxPort;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(value = EventQueue.class, remap = false)
abstract class NumenInboxMixin implements InboxPort {
    @Shadow @Final @Mutable private List<Entry> entries;
    @Shadow @Final private List<Runnable> wakeListeners;
    @Shadow @Final private Journal journal;
    @Shadow @Final private int cap;
    @Shadow private int dropped;
    @Shadow private String freshId() { throw new AssertionError(); }
    @Shadow private static EventTypes.Delivery delivery(Entry e) { throw new AssertionError(); }
    @Unique private InboxGuard strata$guard;

    @Inject(method = "<init>(Lcom/dwinovo/numen/api/agent/inbox/EventQueue$Journal;I)V", at = @At("RETURN"))
    private void strata$storage(CallbackInfo ci) {
        var bounded = new InboxEntries(cap);
        bounded.addAll(entries);
        entries = bounded;
    }

    @Override public boolean strata$blocked() {
        return ((InboxJournal) journal).blocked() || entries instanceof InboxEntries buffer && buffer.blocked();
    }

    @ModifyVariable(method = "<init>(Lcom/dwinovo/numen/api/agent/inbox/EventQueue$Journal;I)V",
            at = @At("HEAD"), argsOnly = true)
    private static Journal strata$journal(Journal storage) {
        return new InboxJournal(storage);
    }

    @Inject(method = "push(Ljava/lang/String;Ljava/lang/String;JZLcom/google/gson/JsonObject;)Z",
            at = @At("HEAD"), cancellable = true)
    private void strata$direct(String type, String text, long now, boolean urgent, JsonObject result,
                               CallbackInfoReturnable<Boolean> ci) {
        ci.setReturnValue(strata$offer(new Entry(type, text, now, urgent, result)));
    }

    @Override public boolean strata$duplicate(String id) {
        return id != null && (((InboxJournal) journal).pending(id) || entries.stream().anyMatch(e -> id.equals(e.id())));
    }

    @Unique private String strata$newId() {
        String id;
        do { id = freshId(); } while (((InboxJournal) journal).pending(id));
        return id;
    }

    @Override public boolean strata$offer(Entry event) {
        if (strata$guard == null) strata$guard = new InboxGuard(cap);
        if (event.id() != null && ((InboxJournal) journal).pending(event.id())) return false;
        boolean urgent = EventQueue.isUrgent(event.type(), event.urgent());
        Entry e = new Entry(event.type(), event.text(), event.ts(), urgent, event.result(), event.id());
        var scope = InboxGuard.scope();
        var change = strata$guard.offer(entries, e, scope == null ? "" : scope.task(),
                scope == null ? event.ts() / 50 : scope.tick(), this::strata$newId);
        if (change == InboxGuard.Change.IGNORED) return false;
        if (change == InboxGuard.Change.EVICTED) dropped++;
        journal.save(entries);
        if (change != InboxGuard.Change.REPLACED && delivery(e).wakes()) {
            for (Runnable listener : List.copyOf(wakeListeners)) listener.run();
        }
        return urgent;
    }

    // Leave Numen's control walls and OWN_CALL/ANY_CALL selection intact. Include at least
    // one waking item in the first slice, even when it follows many ambient reports.
    @ModifyExpressionValue(method = "takeForCall", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/api/agent/inbox/EventQueue;wall()I"))
    private int strata$batchLimit(int wall) {
        if (wall <= cap) return wall;
        for (int i = 0; i < wall; i++) {
            if (delivery(entries.get(i)).wakes() && delivery(entries.get(i)).joins() == EventTypes.Delivery.Joins.ANY_CALL)
                return Math.max(cap, i + 1);
        }
        return wall;
    }

    @Redirect(method = "takeForCall", at = @At(value = "INVOKE",
            target = "Lcom/dwinovo/numen/api/agent/inbox/EventQueue$Journal;save(Ljava/util/List;)V"))
    private void strata$deferSave(Journal storage, List<Entry> remaining) {
        // Save once at RETURN with both the sent and remaining entries.
    }

    @Inject(method = "takeForCall", at = @At("RETURN"))
    private void strata$sent(CallbackInfoReturnable<List<Entry>> ci) {
        ((InboxJournal) journal).sent(ci.getReturnValue(), entries);
    }

    @Override public List<Entry> strata$unseen(List<Entry> batch, String lastUser) {
        return batch.stream().filter(e -> !((InboxJournal) journal).alreadyInjected(e, lastUser)).toList();
    }

    @Override public void strata$acknowledge() {
        ((InboxJournal) journal).acknowledge(entries);
    }
}
