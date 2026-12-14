package com.strata.agent;

import com.dwinovo.numen.api.store.Io;
import java.util.concurrent.atomic.AtomicLong;

/** Observe only inbox writes. A successful write supersedes earlier failures on the serial IO executor. */
public interface JournalHealth {
    boolean strata$writeFailed();

    final class Monitor {
        private final AtomicLong failures = new AtomicLong();
        private volatile long recovered;

        public boolean blocked() { return recovered != failures.get(); }

        public Io observe(Io io) {
            return new Io(job -> io.executor().execute(() -> {
                long before = failures.get();
                job.run();
                if (before == failures.get()) recovered = before;
            }), problem -> {
                failures.incrementAndGet();
                io.onError().accept(problem);
            });
        }
    }
}
