package com.strata.mixin;

import com.dwinovo.numen.pathing.drive.Trip;
import com.dwinovo.numen.pathing.search.Pending;
import com.dwinovo.numen.pathing.search.SearchResult;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.strata.StrataMod;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Wall time on the driver is separate from the worker's queue and run clocks. */
@Mixin(value=Trip.class,remap=false)
abstract class SearchTimingMixin {
    @Shadow private Pending<SearchResult> pending;
    @Unique private long strata$dispatchStart, strata$read, strata$dispatch;

    @Inject(method="dispatch",at=@At("HEAD"))
    private void strata$start(CallbackInfo ci) { strata$dispatchStart = System.nanoTime(); }

    @Inject(method="dispatch",at=@At("RETURN"))
    private void strata$sent(CallbackInfo ci) {
        long elapsed = System.nanoTime()-strata$dispatchStart;
        strata$dispatch += elapsed;
        if (elapsed >= 10_000_000) StrataMod.LOG.info("[strata-search] trip={} dispatchUs={}",
                System.identityHashCode(this),elapsed/1000);
    }

    @WrapMethod(method="abandon")
    private void strata$abandon(Operation<Void> original) {
        long start = System.nanoTime();
        original.call();
        long elapsed = System.nanoTime()-start;
        if (elapsed >= 10_000_000) StrataMod.LOG.info("[strata-search] trip={} cancelUs={}",
                System.identityHashCode(this),elapsed/1000);
    }

    @WrapOperation(method="poll",at=@At(value="INVOKE",
            target="Lcom/dwinovo/numen/pathing/search/Pending;poll()Ljava/lang/Object;"))
    private Object strata$readResult(Pending<?> job,Operation<Object> operation) {
        long start = System.nanoTime();
        Object result = operation.call(job);
        strata$read = System.nanoTime()-start;
        if (result != null) strata$allocated = strata$bytes();
        return result;
    }

    @Unique private long strata$learn, strata$log, strata$splice;
    @Unique private int strata$raised, strata$discarded;
    @Unique private long strata$allocated = -1;

    @Unique private static long strata$bytes() {
        if (java.lang.management.ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean bean
                && bean.isThreadAllocatedMemorySupported() && bean.isThreadAllocatedMemoryEnabled())
            return bean.getCurrentThreadAllocatedBytes();
        return -1;
    }

    @WrapOperation(method="poll",at=@At(value="INVOKE",
            target="Lcom/dwinovo/numen/pathing/search/TripMemory;raise(Lit/unimi/dsi/fastutil/longs/Long2DoubleMap;)Z"))
    private boolean strata$learn(com.dwinovo.numen.pathing.search.TripMemory memory,
            it.unimi.dsi.fastutil.longs.Long2DoubleMap values,Operation<Boolean> op) {
        long start=System.nanoTime();
        strata$raised = values.size();
        try { return op.call(memory,values); } finally { strata$learn=System.nanoTime()-start; }
    }

    @WrapOperation(method="poll",at=@At(value="INVOKE",
            target="Lcom/dwinovo/numen/pathing/drive/Trip;logSearch(Lcom/dwinovo/numen/pathing/search/Search;Lcom/dwinovo/numen/pathing/search/SearchResult;Lcom/dwinovo/numen/pathing/search/Pending;)V"))
    private void strata$log(Trip trip,com.dwinovo.numen.pathing.search.Search search,SearchResult result,
            Pending<?> pending,Operation<Void> op) {
        long start=System.nanoTime();
        try { op.call(trip,search,result,pending); } finally { strata$log=System.nanoTime()-start; }
    }

    @WrapOperation(method="poll",at=@At(value="INVOKE",
            target="Lcom/dwinovo/numen/pathing/drive/Continuation;splice(Lcom/dwinovo/numen/pathing/drive/Course;Lcom/dwinovo/numen/pathing/search/Route;Z)Z"))
    private boolean strata$splice(@org.spongepowered.asm.mixin.injection.Coerce Object continuation,com.dwinovo.numen.pathing.drive.Course course,
            com.dwinovo.numen.pathing.search.Route route,boolean arrived,Operation<Boolean> op) {
        long start=System.nanoTime();
        try { return op.call(continuation,course,route,arrived); } finally { strata$splice=System.nanoTime()-start; }
    }

    @WrapMethod(method="poll")
    private Trip.Event strata$poll(Operation<Trip.Event> original) {
        var job = pending;
        if (job == null) return original.call();
        strata$raised = 0;
        strata$allocated = -1;
        strata$read = strata$dispatch = strata$learn = strata$log = strata$splice = 0;
        long start = System.nanoTime();
        var event = original.call();
        long total = System.nanoTime()-start;
        if (event == Trip.Event.DISCARDED) strata$discarded++;
        if (total >= 10_000_000 || pending != job && StrataMod.LOG.isDebugEnabled()) {
            boolean done = pending != job;
            StrataMod.LOG.info("[strata-search] trip={} result={} pollUs={} readUs={} dispatchUs={} integrateUs={} queueUs={} workerUs={} cpuUs={} learnUs={} logUs={} spliceUs={} raised={} allocatedBytes={} discardedTotal={}",
                    System.identityHashCode(this),event,total/1000,strata$read/1000,strata$dispatch/1000,
                    (total-strata$read-strata$dispatch)/1000,done ? job.queuedNanos()/1000 : -1,
                    done ? job.ranNanos()/1000 : -1,done && job.cpuNanos()>=0 ? job.cpuNanos()/1000 : -1,strata$learn/1000,strata$log/1000,strata$splice/1000,
                    strata$raised, strata$allocated < 0 ? -1 : strata$bytes()-strata$allocated, strata$discarded);
        }
        return event;
    }
}
